package net.zootycoon.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.Vec3;
import net.zootycoon.entity.ZooVehicleEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ZooVehicleRenderer extends EntityRenderer<ZooVehicleEntity> {

    private static final Map<Integer, ItemStack> MODEL_STACK_CACHE = new ConcurrentHashMap<>();
    private static ItemStack truk2BodyStack;
    private static ItemStack truk1DamagedBodyStack;
    private static ItemStack truk2DamagedBodyStack;
    private static ItemStack engineBlockStack;

    public ZooVehicleRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 1.4F;
    }

    private static ItemStack getModelStack(int customModelData) {
        return MODEL_STACK_CACHE.computeIfAbsent(customModelData, cmd -> {
            ItemStack stack = new ItemStack(Items.STRUCTURE_VOID);
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(cmd));
            return stack;
        });
    }

    private static ItemStack getBodyModelStack(ZooVehicleEntity entity, ZooVehicleEntity.VehicleSpec spec) {
        boolean damaged = entity.isDamaged();
        if (spec.bodyCmd() == 10060) {
            if (damaged) {
                if (truk2DamagedBodyStack == null) {
                    truk2DamagedBodyStack = new ItemStack(net.zootycoon.item.ZooItems.TRUK_2_DAMAGED_BODY_MODEL);
                }
                return truk2DamagedBodyStack;
            }
            if (truk2BodyStack == null) {
                truk2BodyStack = new ItemStack(net.zootycoon.item.ZooItems.TRUK_2_BODY_MODEL);
            }
            return truk2BodyStack;
        }
        if (spec.bodyCmd() == 10025 && damaged) {
            if (truk1DamagedBodyStack == null) {
                truk1DamagedBodyStack = new ItemStack(net.zootycoon.item.ZooItems.TRUK_1_DAMAGED_BODY_MODEL);
            }
            return truk1DamagedBodyStack;
        }
        return getModelStack(spec.bodyCmd());
    }

    private static ItemStack getEngineBlockStack() {
        if (engineBlockStack == null) {
            engineBlockStack = new ItemStack(Items.BLAST_FURNACE);
        }
        return engineBlockStack;
    }

    @Override
    public void render(ZooVehicleEntity entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);

        ItemRenderer itemRenderer = Minecraft.getInstance().getItemRenderer();
        ZooVehicleEntity.VehicleSpec spec = entity.getSpec();
        float yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float clearanceY = spec.groundClearanceY();
        float steerAngle = entity.getSteerAngle();
        float wheelSpin = entity.getWheelSpin();
        float crashPitch = entity.getCrashPitch(partialTick);
        float crashRoll = entity.getCrashRoll(partialTick);
        float crashBounceY = entity.getCrashBounceY(partialTick);

        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));

        // 1. Vehicle Body (with 3D Sable crash ragdoll pitch, roll & vertical bounce)
        if (spec.bodyCmd() > 0) {
            poseStack.pushPose();
            Vec3 bodyOff = spec.bodyOffset();
            poseStack.translate(bodyOff.x, clearanceY + bodyOff.y + crashBounceY, bodyOff.z);
            if (Math.abs(crashPitch) > 0.01f) {
                poseStack.mulPose(Axis.XP.rotationDegrees(crashPitch));
            }
            if (Math.abs(crashRoll) > 0.01f) {
                poseStack.mulPose(Axis.ZP.rotationDegrees(crashRoll));
            }
            float bScale = spec.bodyScale();
            poseStack.scale(bScale, bScale, bScale);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            itemRenderer.renderStatic(
                    getBodyModelStack(entity, spec),
                    ItemDisplayContext.NONE,
                    packedLight,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    buffer,
                    entity.level(),
                    entity.getId()
            );
            poseStack.popPose();
        }

        // 1b. 3D Engine Ragdoll Physics Block protruding/tumbling from front hood when damaged & ragdoll active
        if (entity.isCrashableTruck() && entity.isDamaged() && (Math.abs(crashPitch) > 0.05f || Math.abs(crashRoll) > 0.05f || entity.getCrashTicks() > 0)) {
            float engPitch = entity.getEnginePitch(partialTick);
            float engRoll = entity.getEngineRoll(partialTick);
            float engBounce = entity.getEngineBounceY(partialTick);
            boolean durable = entity.isDurableTruck();

            poseStack.pushPose();
            poseStack.translate(durable ? 0.0 : 0.14, clearanceY + (durable ? 1.15 : 1.32) + crashBounceY + engBounce, 2.25);
            poseStack.mulPose(Axis.XP.rotationDegrees(crashPitch + engPitch));
            poseStack.mulPose(Axis.ZP.rotationDegrees(crashRoll + engRoll));
            poseStack.mulPose(Axis.YP.rotationDegrees(engRoll * 0.65f));
            float eScale = durable ? 0.78f : 1.05f;
            poseStack.scale(eScale, eScale, eScale);
            itemRenderer.renderStatic(
                    getEngineBlockStack(),
                    ItemDisplayContext.NONE,
                    packedLight,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    buffer,
                    entity.level(),
                    entity.getId()
            );
            poseStack.popPose();
        }

        // 2. Steering Wheel
        if (spec.steerCmd() > 0) {
            poseStack.pushPose();
            Vec3 steerOff = spec.steerOffset();
            poseStack.translate(steerOff.x, clearanceY + steerOff.y + crashBounceY, steerOff.z);
            if (Math.abs(crashPitch) > 0.01f) {
                poseStack.mulPose(Axis.XP.rotationDegrees(crashPitch));
            }
            if (Math.abs(crashRoll) > 0.01f) {
                poseStack.mulPose(Axis.ZP.rotationDegrees(crashRoll));
            }
            poseStack.mulPose(Axis.ZP.rotationDegrees(-steerAngle * 2.5F));
            float sScale = spec.steerScale();
            poseStack.scale(sScale, sScale, sScale);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            itemRenderer.renderStatic(
                    getModelStack(spec.steerCmd()),
                    ItemDisplayContext.NONE,
                    packedLight,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    buffer,
                    entity.level(),
                    entity.getId()
            );
            poseStack.popPose();
        }

        // 3. Wheels
        for (ZooVehicleEntity.WheelSpec wheel : spec.wheels()) {
            poseStack.pushPose();
            Vec3 wOff = wheel.offset();
            poseStack.translate(wOff.x, clearanceY + wOff.y, wOff.z);
            if (wheel.steered()) {
                float damagedToe = (entity.isDamaged() && !entity.isDurableTruck()) ? (wOff.x > 0 ? -14.0f : 9.0f) : 0.0f;
                poseStack.mulPose(Axis.YP.rotationDegrees(steerAngle + damagedToe));
                if (entity.isDamaged() && !entity.isDurableTruck() && Math.abs(crashRoll) > 0.05f) {
                    poseStack.mulPose(Axis.ZP.rotationDegrees(wOff.x > 0 ? 10.0f : -6.0f));
                }
            }
            poseStack.mulPose(Axis.XP.rotationDegrees(wheelSpin));
            float wScale = wheel.scale();
            poseStack.scale(wScale, wScale, wScale);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            itemRenderer.renderStatic(
                    getModelStack(wheel.cmd()),
                    ItemDisplayContext.NONE,
                    packedLight,
                    OverlayTexture.NO_OVERLAY,
                    poseStack,
                    buffer,
                    entity.level(),
                    entity.getId()
            );
            poseStack.popPose();
        }

        // 4. Vehicle Headlights & Flashlight Beam
        ZooVehicleHeadlightRenderer.renderHeadlights(entity, partialTick, poseStack, buffer);

        poseStack.popPose();
    }

    @Override
    public boolean shouldRender(ZooVehicleEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return frustum.isVisible(entity.getBoundingBox().inflate(28.0D));
    }

    @Override
    public ResourceLocation getTextureLocation(ZooVehicleEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
