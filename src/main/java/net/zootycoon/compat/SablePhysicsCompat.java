package net.zootycoon.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.zootycoon.ZooTycoonMod;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safe bridge to Sable (https://github.com/ryanhcode/sable) rigid-body physics for
 * Truk 1 (zil-130) and Truk 2 (zil-130_black) hard crash & engine ragdoll effects.
 */
public final class SablePhysicsCompat {

    private static volatile boolean ragdollEnabled = true;
    private static volatile boolean reflectionInitialized = false;
    private static volatile boolean sableAvailable = false;

    private static Class<?> subLevelPhysicsSystemClass;
    private static Field inPhysicsStepField;
    private static Method getSystemMethod;
    private static Method getPipelineMethod;
    private static Method addObjectMethod;
    private static Method removeObjectMethod;

    private static Class<?> arbitraryPhysicsObjectClass;
    private static Class<?> boxPhysicsObjectClass;
    private static Constructor<?> boxConstructor;
    private static Method updatePoseMethod;
    private static Method getPoseMethod;

    private static Class<?> pose3dClass;
    private static Class<?> pose3dcClass;
    private static Constructor<?> pose3dConstructor;
    private static Method posePositionMethod;
    private static Method poseOrientationMethod;

    private static Class<?> physicsPipelineClass;
    private static Class<?> physicsPipelineBodyClass;
    private static Method applyImpulseMethod;

    private static final Map<UUID, CrashRagdollSession> ACTIVE_SESSIONS = new ConcurrentHashMap<>();

    public static final int RAGDOLL_DURATION_TICKS = 70;

    public record RagdollPose(
            float pitchDeg,
            float rollDeg,
            float bounceY,
            float enginePitchDeg,
            float engineRollDeg,
            float engineBounceY
    ) {
        public static final RagdollPose ZERO = new RagdollPose(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static final class CrashRagdollSession {
        final UUID entityId;
        final boolean durableTruck; // true for Truk 1 (zil-130), false for Truk 2 (zil-130_black)
        final float restingPitch;
        final float restingRoll;
        final float restingBounceY;

        int ticksElapsed;
        float pitch;
        float roll;
        float bounceY;
        float pitchVel;
        float rollVel;
        float bounceVel;

        float enginePitch;
        float engineRoll;
        float engineBounceY;
        float enginePitchVel;
        float engineRollVel;
        float engineBounceVel;

        Object sableSystem;
        Object sableBoxObject;
        Object sableEngineBoxObject;

        CrashRagdollSession(UUID entityId, boolean durableTruck, float impactDirX, float impactDirZ, float impactSpeed) {
            this.entityId = entityId;
            this.durableTruck = durableTruck;

            float clampedSpeed = Mth.clamp(Float.isFinite(impactSpeed) ? Math.abs(impactSpeed) : 0.40f, 0.25f, 1.25f);
            float intensity = durableTruck ? 0.45f : 1.0f;
            float rollSign = (Math.abs(impactDirX) > 0.05f) ? Math.signum(impactDirX) : 1.0f;

            this.restingPitch = durableTruck ? 3.5f : 11.5f;
            this.restingRoll = durableTruck ? -2.2f : (rollSign * 16.5f);
            this.restingBounceY = durableTruck ? -0.02f : -0.10f;

            // Immediate initial jolt so frame 1 of crash is visibly dramatic
            this.pitch = durableTruck ? -7.5f : -18.0f;
            this.roll = rollSign * (durableTruck ? 5.5f : 15.0f);
            this.bounceY = durableTruck ? 0.18f : 0.42f;

            this.pitchVel = (durableTruck ? -11.5f : -26.0f) * (0.75f + clampedSpeed) * intensity;
            this.rollVel = rollSign * (durableTruck ? 8.5f : 22.5f) * (0.75f + clampedSpeed);
            this.bounceVel = (durableTruck ? 0.22f : 0.48f) * (0.75f + clampedSpeed);

            // Engine block ragdoll: pops upward out of the hood and tumbles in 3D with gravity & bounces
            this.engineBounceY = durableTruck ? 0.22f : 0.55f;
            this.engineBounceVel = (durableTruck ? 0.28f : 0.62f) * (0.8f + clampedSpeed);
            this.enginePitch = durableTruck ? 18.0f : 42.0f;
            this.engineRoll = -rollSign * (durableTruck ? 14.0f : 36.0f);
            this.enginePitchVel = (durableTruck ? 24.0f : 58.0f) * (0.8f + clampedSpeed);
            this.engineRollVel = -rollSign * (durableTruck ? 19.0f : 48.0f) * (0.8f + clampedSpeed);
        }
    }

    private SablePhysicsCompat() {
    }

    public static boolean isRagdollEnabled() {
        return ragdollEnabled;
    }

    public static void setRagdollEnabled(boolean enabled) {
        ragdollEnabled = enabled;
        if (!enabled) {
            clearAllSessions();
        }
    }

    public static boolean toggleRagdoll() {
        boolean next = !ragdollEnabled;
        setRagdollEnabled(next);
        return next;
    }

    private static synchronized void ensureInitialized() {
        if (reflectionInitialized) {
            return;
        }
        reflectionInitialized = true;
        try {
            boolean loaded = FabricLoader.getInstance() != null && FabricLoader.getInstance().isModLoaded("sable");
            if (!loaded) {
                return;
            }
            ClassLoader cl = SablePhysicsCompat.class.getClassLoader();
            subLevelPhysicsSystemClass = Class.forName("dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem", false, cl);
            inPhysicsStepField = subLevelPhysicsSystemClass.getField("IN_PHYSICS_STEP");
            getSystemMethod = subLevelPhysicsSystemClass.getMethod("get", Level.class);
            getPipelineMethod = subLevelPhysicsSystemClass.getMethod("getPipeline");

            arbitraryPhysicsObjectClass = Class.forName("dev.ryanhcode.sable.api.physics.object.ArbitraryPhysicsObject", false, cl);
            addObjectMethod = subLevelPhysicsSystemClass.getMethod("addObject", arbitraryPhysicsObjectClass);
            removeObjectMethod = subLevelPhysicsSystemClass.getMethod("removeObject", arbitraryPhysicsObjectClass);

            pose3dClass = Class.forName("dev.ryanhcode.sable.companion.math.Pose3d", false, cl);
            pose3dcClass = Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc", false, cl);
            pose3dConstructor = pose3dClass.getConstructor(Vector3d.class, Quaterniond.class, Vector3d.class, Vector3d.class);
            posePositionMethod = pose3dcClass.getMethod("position");
            poseOrientationMethod = pose3dcClass.getMethod("orientation");

            boxPhysicsObjectClass = Class.forName("dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject", false, cl);
            boxConstructor = boxPhysicsObjectClass.getConstructor(pose3dcClass, Vector3dc.class, double.class);
            updatePoseMethod = boxPhysicsObjectClass.getMethod("updatePose");
            getPoseMethod = boxPhysicsObjectClass.getMethod("getPose");

            physicsPipelineClass = Class.forName("dev.ryanhcode.sable.api.physics.PhysicsPipeline", false, cl);
            physicsPipelineBodyClass = Class.forName("dev.ryanhcode.sable.api.physics.PhysicsPipelineBody", false, cl);
            applyImpulseMethod = physicsPipelineClass.getMethod(
                    "applyLinearAndAngularImpulse",
                    physicsPipelineBodyClass,
                    Vector3dc.class,
                    Vector3dc.class,
                    boolean.class
            );

            sableAvailable = true;
            ZooTycoonMod.LOGGER.info("Sable physics compatibility initialized successfully.");
        } catch (Throwable t) {
            sableAvailable = false;
            ZooTycoonMod.LOGGER.info("Sable runtime bridge using built-in 3D rigid-body ragdoll solver ({}).", t.getClass().getSimpleName());
        }
    }

    private static boolean isInSablePhysicsStep() {
        if (!sableAvailable || inPhysicsStepField == null) {
            return false;
        }
        try {
            return inPhysicsStepField.getBoolean(null);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static RagdollPose startCrashRagdoll(
            Level level,
            UUID entityId,
            Vec3 position,
            float yawDeg,
            Vec3 impactDir,
            float impactSpeed,
            boolean durableTruck
    ) {
        if (entityId == null) {
            return RagdollPose.ZERO;
        }
        stopCrashRagdoll(entityId);

        if (!ragdollEnabled) {
            return RagdollPose.ZERO;
        }

        double dirX = (impactDir != null && Double.isFinite(impactDir.x)) ? impactDir.x : 0.35;
        double dirZ = (impactDir != null && Double.isFinite(impactDir.z)) ? impactDir.z : 1.0;
        float safeSpeed = Float.isFinite(impactSpeed) ? Mth.clamp(Math.abs(impactSpeed), 0.28f, 1.20f) : 0.45f;

        CrashRagdollSession session = new CrashRagdollSession(entityId, durableTruck, (float) dirX, (float) dirZ, safeSpeed);

        ensureInitialized();
        if (sableAvailable && level != null && !level.isClientSide && !isInSablePhysicsStep()) {
            try {
                Object system = getSystemMethod.invoke(null, level);
                if (system != null) {
                    double px = (position != null && Double.isFinite(position.x)) ? position.x : 0.0;
                    double py = (position != null && Double.isFinite(position.y)) ? position.y + 1.2 : 64.0;
                    double pz = (position != null && Double.isFinite(position.z)) ? position.z : 0.0;

                    Vector3d posVec = new Vector3d(px, py, pz);
                    Quaterniond rotQuat = new Quaterniond().rotateY(Math.toRadians(Float.isFinite(yawDeg) ? -yawDeg : 0.0));
                    Vector3d scaleVec = new Vector3d(1.0, 1.0, 1.0);
                    Vector3d centerPoint = new Vector3d(0.0, 0.5, 0.0);

                    Object initialPose = pose3dConstructor.newInstance(posVec, rotQuat, scaleVec, centerPoint);
                    Vector3d halfExtents = new Vector3d(1.05, 0.85, 2.45);
                    double mass = durableTruck ? 1800.0 : 1150.0;

                    Object boxObj = boxConstructor.newInstance(initialPose, halfExtents, mass);
                    addObjectMethod.invoke(system, boxObj);

                    // Second Sable BoxPhysicsObject specifically for the 3D Engine block ragdoll
                    Vector3d engPosVec = new Vector3d(px, py + 1.1, pz);
                    Object engInitialPose = pose3dConstructor.newInstance(engPosVec, new Quaterniond(rotQuat), scaleVec, new Vector3d(0.0, 0.25, 0.0));
                    Object engBoxObj = boxConstructor.newInstance(engInitialPose, new Vector3d(0.45, 0.45, 0.55), 320.0);
                    addObjectMethod.invoke(system, engBoxObj);

                    Object pipeline = getPipelineMethod.invoke(system);
                    if (pipeline != null && physicsPipelineBodyClass.isInstance(boxObj)) {
                        double impulseScale = durableTruck ? 1100.0 : 2600.0;
                        Vector3d linearImpulse = new Vector3d(
                                Mth.clamp(dirX, -1.0, 1.0) * impulseScale * safeSpeed,
                                (durableTruck ? 520.0 : 1280.0) * safeSpeed,
                                Mth.clamp(dirZ, -1.0, 1.0) * impulseScale * safeSpeed
                        );
                        Vector3d angularImpulse = new Vector3d(
                                (durableTruck ? -420.0 : -1120.0) * safeSpeed,
                                (dirX >= 0 ? 240.0 : -240.0) * safeSpeed,
                                (dirX >= 0 ? 1.0 : -1.0) * (durableTruck ? 360.0 : 980.0) * safeSpeed
                        );
                        applyImpulseMethod.invoke(pipeline, boxObj, linearImpulse, angularImpulse, true);

                        if (physicsPipelineBodyClass.isInstance(engBoxObj)) {
                            Vector3d engLinear = new Vector3d(
                                    Mth.clamp(dirX, -1.0, 1.0) * 480.0 * safeSpeed,
                                    (durableTruck ? 450.0 : 950.0) * safeSpeed,
                                    Mth.clamp(dirZ, -1.0, 1.0) * 480.0 * safeSpeed
                            );
                            Vector3d engAngular = new Vector3d(520.0 * safeSpeed, -380.0 * safeSpeed, 610.0 * safeSpeed);
                            applyImpulseMethod.invoke(pipeline, engBoxObj, engLinear, engAngular, true);
                        }
                    }

                    session.sableSystem = system;
                    session.sableBoxObject = boxObj;
                    session.sableEngineBoxObject = engBoxObj;
                }
            } catch (Throwable t) {
                safeRemoveFromSable(session);
            }
        }

        ACTIVE_SESSIONS.put(entityId, session);
        return stepCrashRagdoll(entityId);
    }

    public static RagdollPose stepCrashRagdoll(UUID entityId) {
        if (entityId == null || !ragdollEnabled) {
            return RagdollPose.ZERO;
        }
        CrashRagdollSession session = ACTIVE_SESSIONS.get(entityId);
        if (session == null) {
            return RagdollPose.ZERO;
        }

        session.ticksElapsed++;

        // 1. Step 3D rigid-body spring-damper solver for truck chassis
        float springK = session.durableTruck ? 0.22f : 0.16f;
        float damping = session.durableTruck ? 0.80f : 0.85f;

        float pitchForce = (session.restingPitch - session.pitch) * springK;
        float rollForce = (session.restingRoll - session.roll) * springK;
        float bounceForce = (session.restingBounceY - session.bounceY) * 0.25f;

        session.pitchVel = (session.pitchVel + pitchForce) * damping;
        session.rollVel = (session.rollVel + rollForce) * damping;
        session.bounceVel = (session.bounceVel + bounceForce - 0.035f) * 0.82f;

        session.pitch += session.pitchVel;
        session.roll += session.rollVel;
        session.bounceY += session.bounceVel;
        if (session.bounceY < session.restingBounceY) {
            session.bounceY = session.restingBounceY;
            if (session.bounceVel < -0.04f) {
                session.bounceVel = -session.bounceVel * 0.58f;
            } else {
                session.bounceVel = 0.0f;
            }
        }

        // 2. Step ballistic multi-bounce 3D ragdoll for the Engine block
        session.engineBounceVel -= 0.068f; // gravity
        session.engineBounceY += session.engineBounceVel;
        if (session.engineBounceY <= 0.0f) {
            session.engineBounceY = 0.0f;
            if (Math.abs(session.engineBounceVel) > 0.05f) {
                session.engineBounceVel = -session.engineBounceVel * 0.62f;
                session.enginePitchVel *= 0.78f;
                session.engineRollVel = -session.engineRollVel * 0.75f;
            } else {
                session.engineBounceVel = 0.0f;
                session.enginePitchVel *= 0.65f;
                session.engineRollVel *= 0.65f;
            }
        }
        session.enginePitch += session.enginePitchVel;
        session.engineRoll += session.engineRollVel;
        session.enginePitchVel *= 0.91f;
        session.engineRollVel *= 0.91f;

        // 3. Blend with Sable BoxPhysicsObject orientation if active and safe
        if (session.sableBoxObject != null && session.sableSystem != null && !isInSablePhysicsStep()) {
            try {
                updatePoseMethod.invoke(session.sableBoxObject);
                Object pose = getPoseMethod.invoke(session.sableBoxObject);
                if (pose != null) {
                    Quaterniond q = (Quaterniond) poseOrientationMethod.invoke(pose);
                    if (q != null && Double.isFinite(q.x) && Double.isFinite(q.y) && Double.isFinite(q.z) && Double.isFinite(q.w)) {
                        Vector3d euler = new Vector3d();
                        q.getEulerAnglesXYZ(euler);
                        float sablePitch = (float) Math.toDegrees(euler.x);
                        float sableRoll = (float) Math.toDegrees(euler.z);
                        if (Float.isFinite(sablePitch) && Float.isFinite(sableRoll)) {
                            float blend = Math.max(0.0f, 1.0f - (session.ticksElapsed / (float) RAGDOLL_DURATION_TICKS)) * 0.35f;
                            session.pitch = Mth.lerp(blend, session.pitch, Mth.clamp(sablePitch, -32.0f, 32.0f));
                            session.roll = Mth.lerp(blend, session.roll, Mth.clamp(sableRoll, -35.0f, 35.0f));
                        }
                    }
                }
                if (session.sableEngineBoxObject != null) {
                    updatePoseMethod.invoke(session.sableEngineBoxObject);
                    Object engPose = getPoseMethod.invoke(session.sableEngineBoxObject);
                    if (engPose != null) {
                        Quaterniond eq = (Quaterniond) poseOrientationMethod.invoke(engPose);
                        if (eq != null && Double.isFinite(eq.x) && Double.isFinite(eq.y) && Double.isFinite(eq.z) && Double.isFinite(eq.w)) {
                            Vector3d eEuler = new Vector3d();
                            eq.getEulerAnglesXYZ(eEuler);
                            float ePitch = (float) Math.toDegrees(eEuler.x);
                            float eRoll = (float) Math.toDegrees(eEuler.z);
                            if (Float.isFinite(ePitch) && Float.isFinite(eRoll)) {
                                session.enginePitch = Mth.lerp(0.30f, session.enginePitch, ePitch);
                                session.engineRoll = Mth.lerp(0.30f, session.engineRoll, eRoll);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                safeRemoveFromSable(session);
            }
        }

        float maxAngle = session.durableTruck ? 18.0f : 35.0f;
        float safePitch = sanitizeFloat(session.pitch, -maxAngle, maxAngle, session.restingPitch);
        float safeRoll = sanitizeFloat(session.roll, -maxAngle, maxAngle, session.restingRoll);
        float safeBounce = sanitizeFloat(session.bounceY, -0.25f, 0.65f, session.restingBounceY);

        float safeEngPitch = sanitizeFloat(session.enginePitch, -180.0f, 180.0f, 22.0f);
        float safeEngRoll = sanitizeFloat(session.engineRoll, -180.0f, 180.0f, -18.0f);
        float safeEngBounce = sanitizeFloat(session.engineBounceY, 0.0f, 1.35f, 0.0f);

        if (session.ticksElapsed >= RAGDOLL_DURATION_TICKS) {
            safeRemoveFromSable(session);
            ACTIVE_SESSIONS.remove(entityId);
            return getRestingDamagedPose(session.durableTruck);
        }

        return new RagdollPose(safePitch, safeRoll, safeBounce, safeEngPitch, safeEngRoll, safeEngBounce);
    }

    public static RagdollPose getRestingDamagedPose(boolean durableTruck) {
        if (!ragdollEnabled) {
            return RagdollPose.ZERO;
        }
        if (durableTruck) {
            return new RagdollPose(3.5f, -2.2f, -0.02f, 16.0f, -12.0f, 0.08f);
        }
        return new RagdollPose(11.5f, 16.5f, -0.10f, 34.0f, -28.0f, 0.16f);
    }

    public static void stopCrashRagdoll(UUID entityId) {
        if (entityId == null) {
            return;
        }
        CrashRagdollSession session = ACTIVE_SESSIONS.remove(entityId);
        if (session != null) {
            safeRemoveFromSable(session);
        }
    }

    public static void clearAllSessions() {
        for (UUID id : ACTIVE_SESSIONS.keySet()) {
            stopCrashRagdoll(id);
        }
        ACTIVE_SESSIONS.clear();
    }

    private static void safeRemoveFromSable(CrashRagdollSession session) {
        if (session == null) {
            return;
        }
        Object sys = session.sableSystem;
        Object box = session.sableBoxObject;
        Object engBox = session.sableEngineBoxObject;
        session.sableSystem = null;
        session.sableBoxObject = null;
        session.sableEngineBoxObject = null;
        if (sys != null && removeObjectMethod != null && !isInSablePhysicsStep()) {
            try {
                if (box != null) {
                    removeObjectMethod.invoke(sys, box);
                }
            } catch (Throwable ignored) {
            }
            try {
                if (engBox != null) {
                    removeObjectMethod.invoke(sys, engBox);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static float sanitizeFloat(float value, float min, float max, float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return Mth.clamp(value, min, max);
    }
}
