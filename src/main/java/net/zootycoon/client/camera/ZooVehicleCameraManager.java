package net.zootycoon.client.camera;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.zootycoon.entity.ZooVehicleEntity;

public class ZooVehicleCameraManager {

    private static float distance = 5.5F;
    private static int trackedVehicleId = -1;
    private static float lastVehicleYaw = 0.0F;
    private static float expectedPlayerYaw = 0.0F;
    private static float expectedPlayerPitch = 0.0F;
    private static int mouseLookCooldownTicks = 0;

    private static void resetTracking() {
        trackedVehicleId = -1;
        mouseLookCooldownTicks = 0;
    }

    public static void tick(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) {
            resetTracking();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        if (!(mc.player.getVehicle() instanceof ZooVehicleEntity vehicle)) {
            resetTracking();
            return;
        }

        float currentVehicleYaw = vehicle.getYRot();
        float playerYaw = mc.player.getYRot();
        float playerPitch = mc.player.getXRot();

        if (trackedVehicleId != vehicle.getId()) {
            trackedVehicleId = vehicle.getId();
            lastVehicleYaw = currentVehicleYaw;
            expectedPlayerYaw = playerYaw;
            expectedPlayerPitch = playerPitch;
            mouseLookCooldownTicks = 0;
            return;
        }

        float manualYawDelta = Math.abs(Mth.wrapDegrees(playerYaw - expectedPlayerYaw));
        float manualPitchDelta = Math.abs(playerPitch - expectedPlayerPitch);
        if (manualYawDelta > 0.25F || manualPitchDelta > 0.25F) {
            mouseLookCooldownTicks = 22;
        } else if (mouseLookCooldownTicks > 0) {
            mouseLookCooldownTicks--;
        }

        float vehicleTurnDelta = Mth.wrapDegrees(currentVehicleYaw - lastVehicleYaw);
        float newPlayerYaw = playerYaw + vehicleTurnDelta;

        float forwardSpeed = vehicle.getForwardSpeed();
        boolean movingForward = forwardSpeed > 0.015F || mc.player.zza > 0.05F;
        if (movingForward && mouseLookCooldownTicks <= 0) {
            float offsetToVehicle = Mth.wrapDegrees(currentVehicleYaw - newPlayerYaw);
            if (Math.abs(offsetToVehicle) > 0.15F) {
                float alignFactor = Mth.clamp(0.08F + Math.abs(forwardSpeed) * 0.14F, 0.08F, 0.18F);
                newPlayerYaw += offsetToVehicle * alignFactor;
            } else if (Math.abs(offsetToVehicle) > 0.001F) {
                newPlayerYaw += offsetToVehicle;
            }
        }

        if (Math.abs(newPlayerYaw - playerYaw) > 0.0001F) {
            mc.player.setYRot(newPlayerYaw);
            mc.player.setYHeadRot(newPlayerYaw);
        }

        lastVehicleYaw = currentVehicleYaw;
        expectedPlayerYaw = mc.player.getYRot();
        expectedPlayerPitch = playerPitch;
    }

    public static void onScroll(double vertical) {
        if (vertical > 0) {
            // Scroll UP: zoom closer to vehicle
            distance = Math.max(2.0F, distance - 0.5F);
        } else if (vertical < 0) {
            // Scroll DOWN: zoom further away from vehicle
            distance = Math.min(16.0F, distance + 0.5F);
        }
    }

    public static float getDistance() {
        return distance;
    }

    public static void setDistance(float newDist) {
        distance = Mth.clamp(newDist, 2.0F, 16.0F);
    }

    public static boolean isVehicleThirdPersonBack(Minecraft mc) {
        return mc != null
                && mc.player != null
                && mc.player.getVehicle() instanceof ZooVehicleEntity
                && mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK;
    }
}
