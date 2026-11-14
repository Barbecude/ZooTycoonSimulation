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
 *
 * Designed with 100% crash-isolation:
 * - Resolves Sable classes/methods dynamically so Mojang-to-Intermediary mapping differences never fail.
 * - Guards against SubLevelPhysicsSystem.IN_PHYSICS_STEP re-entrancy panics in native Rapier JNI.
 * - Sanitizes all vectors, quaternions, masses, and impulses against NaN/Infinity.
 * - Falls back seamlessly to a deterministic 3D rigid-body ragdoll solver when Sable is inactive or outside a sublevel step.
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

    public static final int RAGDOLL_DURATION_TICKS = 60;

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

        CrashRagdollSession(UUID entityId, boolean durableTruck, float impactDirX, float impactDirZ, float impactSpeed) {
            this.entityId = entityId;
            this.durableTruck = durableTruck;

            float clampedSpeed = Mth.clamp(Float.isFinite(impactSpeed) ? Math.abs(impactSpeed) : 0.35f, 0.20f, 1.20f);
            float intensity = durableTruck ? 0.42f : 1.0f;

            this.restingPitch = durableTruck ? 2.2f : 7.5f;
            this.restingRoll = durableTruck ? -1.4f : (impactDirX >= 0.0f ? 11.5f : -11.5f);
            this.restingBounceY = durableTruck ? -0.015f : -0.065f;

            this.pitchVel = (durableTruck ? -8.5f : -19.0f) * (0.7f + clampedSpeed) * intensity;
            this.rollVel = (impactDirX >= 0.0f ? 1.0f : -1.0f) * (durableTruck ? 6.0f : 16.5f) * (0.7f + clampedSpeed);
            this.bounceVel = (durableTruck ? 0.14f : 0.32f) * (0.7f + clampedSpeed);

            this.enginePitchVel = this.pitchVel * 1.45f;
            this.engineRollVel = -this.rollVel * 1.35f;
            this.engineBounceVel = this.bounceVel * 1.25f;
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

    /**
     * Starts a crash ragdoll session for Truk 1 (durableTruck = true) or Truk 2 (durableTruck = false).
     */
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

        double dirX = (impactDir != null && Double.isFinite(impactDir.x)) ? impactDir.x : 0.25;
        double dirZ = (impactDir != null && Double.isFinite(impactDir.z)) ? impactDir.z : 1.0;
        float safeSpeed = Float.isFinite(impactSpeed) ? Mth.clamp(Math.abs(impactSpeed), 0.22f, 1.10f) : 0.35f;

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

                    Object pipeline = getPipelineMethod.invoke(system);
                    if (pipeline != null && physicsPipelineBodyClass.isInstance(boxObj)) {
                        double impulseScale = durableTruck ? 950.0 : 2100.0;
                        Vector3d linearImpulse = new Vector3d(
                                Mth.clamp(dirX, -1.0, 1.0) * impulseScale * safeSpeed,
                                (durableTruck ? 420.0 : 980.0) * safeSpeed,
                                Mth.clamp(dirZ, -1.0, 1.0) * impulseScale * safeSpeed
                        );
                        Vector3d angularImpulse = new Vector3d(
                                (durableTruck ? -320.0 : -860.0) * safeSpeed,
                                (dirX >= 0 ? 180.0 : -180.0) * safeSpeed,
                                (dirX >= 0 ? 1.0 : -1.0) * (durableTruck ? 260.0 : 790.0) * safeSpeed
                        );
                        applyImpulseMethod.invoke(pipeline, boxObj, linearImpulse, angularImpulse, true);
                    }

                    session.sableSystem = system;
                    session.sableBoxObject = boxObj;
                }
            } catch (Throwable t) {
                // Never propagate Sable errors; deterministic 3D solver continues seamlessly.
                safeRemoveFromSable(session);
            }
        }

        ACTIVE_SESSIONS.put(entityId, session);
        return stepCrashRagdoll(entityId);
    }

    /**
     * Advances the active crash ragdoll session by 1 tick and returns the current sanitized 3D pose.
     */
    public static RagdollPose stepCrashRagdoll(UUID entityId) {
        if (entityId == null || !ragdollEnabled) {
            return RagdollPose.ZERO;
        }
        CrashRagdollSession session = ACTIVE_SESSIONS.get(entityId);
        if (session == null) {
            return RagdollPose.ZERO;
        }

        session.ticksElapsed++;

        // Step deterministic 3D spring-damper rigid body solver for chassis + engine hood
        float springK = session.durableTruck ? 0.24f : 0.18f;
        float damping = session.durableTruck ? 0.76f : 0.82f;

        float pitchForce = (session.restingPitch - session.pitch) * springK;
        float rollForce = (session.restingRoll - session.roll) * springK;
        float bounceForce = (session.restingBounceY - session.bounceY) * 0.28f;

        session.pitchVel = (session.pitchVel + pitchForce) * damping;
        session.rollVel = (session.rollVel + rollForce) * damping;
        session.bounceVel = (session.bounceVel + bounceForce) * 0.78f;

        session.pitch += session.pitchVel;
        session.roll += session.rollVel;
        session.bounceY += session.bounceVel;

        // Engine hood secondary ragdoll oscillation
        float engineSpringK = 0.31f;
        float engineDamping = 0.80f;
        session.enginePitchVel = (session.enginePitchVel + (session.restingPitch * 1.25f - session.enginePitch) * engineSpringK) * engineDamping;
        session.engineRollVel = (session.engineRollVel + (-session.restingRoll * 0.85f - session.engineRoll) * engineSpringK) * engineDamping;
        session.engineBounceVel = (session.engineBounceVel - session.engineBounceY * 0.34f) * 0.76f;

        session.enginePitch += session.enginePitchVel;
        session.engineRoll += session.engineRollVel;
        session.engineBounceY += session.engineBounceVel;

        // Blend with Sable BoxPhysicsObject orientation if active and safe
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
                            session.pitch = Mth.lerp(blend, session.pitch, Mth.clamp(sablePitch, -28.0f, 28.0f));
                            session.roll = Mth.lerp(blend, session.roll, Mth.clamp(sableRoll, -32.0f, 32.0f));
                        }
                    }
                }
            } catch (Throwable ignored) {
                safeRemoveFromSable(session);
            }
        }

        float maxAngle = session.durableTruck ? 14.0f : 30.0f;
        float safePitch = sanitizeFloat(session.pitch, -maxAngle, maxAngle, session.restingPitch);
        float safeRoll = sanitizeFloat(session.roll, -maxAngle, maxAngle, session.restingRoll);
        float safeBounce = sanitizeFloat(session.bounceY, -0.25f, 0.45f, session.restingBounceY);

        float safeEngPitch = sanitizeFloat(session.enginePitch, -35.0f, 35.0f, 0.0f);
        float safeEngRoll = sanitizeFloat(session.engineRoll, -35.0f, 35.0f, 0.0f);
        float safeEngBounce = sanitizeFloat(session.engineBounceY, -0.20f, 0.35f, 0.0f);

        if (session.ticksElapsed >= RAGDOLL_DURATION_TICKS) {
            safeRemoveFromSable(session);
            ACTIVE_SESSIONS.remove(entityId);
            return new RagdollPose(
                    session.restingPitch,
                    session.restingRoll,
                    session.restingBounceY,
                    session.restingPitch * 0.8f,
                    -session.restingRoll * 0.5f,
                    0.0f
            );
        }

        return new RagdollPose(safePitch, safeRoll, safeBounce, safeEngPitch, safeEngRoll, safeEngBounce);
    }

    /**
     * Returns the resting post-crash pose when a truck is damaged and its active ragdoll phase has finished.
     */
    public static RagdollPose getRestingDamagedPose(boolean durableTruck) {
        if (!ragdollEnabled) {
            return RagdollPose.ZERO;
        }
        if (durableTruck) {
            return new RagdollPose(2.2f, -1.4f, -0.015f, 1.5f, 0.8f, 0.0f);
        }
        return new RagdollPose(7.5f, 11.5f, -0.065f, 6.0f, -5.5f, 0.0f);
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
        session.sableSystem = null;
        session.sableBoxObject = null;
        if (sys != null && box != null && removeObjectMethod != null && !isInSablePhysicsStep()) {
            try {
                removeObjectMethod.invoke(sys, box);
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
