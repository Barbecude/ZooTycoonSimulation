package net.zootycoon.tier1;

import net.minecraft.world.phys.Vec3;
import net.zootycoon.TestHelper;
import net.zootycoon.compat.SablePhysicsCompat;
import net.zootycoon.entity.ZooVehicleEntity;
import net.zootycoon.item.ZooItems;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Tier 1 - F26: Truck 1 & Truck 2 Hard Crash, Durable Truck 1, Animal Ejection & Sable Ragdoll")
public class F26_TruckHardCrashSableRagdollTest {

    @BeforeAll
    static void setup() {
        TestHelper.ensureMinecraftBootstrapped();
    }

    @Test
    @DisplayName("F26-1: Only Truk 1 (zil-130) and Truk 2 (zil-130_black) use hard crash logic")
    void testOnlyTruk1AndTruk2AreCrashableAndTruk1IsDurable() {
        assertTrue(ZooVehicleEntity.isCrashableTruckType("zil-130"), "Truk 1 (zil-130) must be crashable");
        assertTrue(ZooVehicleEntity.isCrashableTruckType("zil-130_black"), "Truk 2 (zil-130_black) must be crashable");
        assertFalse(ZooVehicleEntity.isCrashableTruckType("jeep_cj-5_1964"), "Jeep must not use truck hard-crash logic");
        assertFalse(ZooVehicleEntity.isCrashableTruckType("golf_cart_white"), "Golf cart must not use truck hard-crash logic");
    }

    @Test
    @DisplayName("F26-2: SablePhysicsCompat ragdoll toggle (/zootycoon ragdol) and durable Truk 1 vs Truk 2 profile")
    void testSablePhysicsRagdollToggleAndDurabilityProfileWithoutForceClose() {
        SablePhysicsCompat.setRagdollEnabled(true);
        assertTrue(SablePhysicsCompat.isRagdollEnabled());

        UUID truk1Id = UUID.randomUUID();
        UUID truk2Id = UUID.randomUUID();

        // Start crash ragdoll for durable Truk 1 vs heavy-damage Truk 2
        SablePhysicsCompat.RagdollPose pose1 = SablePhysicsCompat.startCrashRagdoll(
                null, truk1Id, new Vec3(10.0, 64.0, 10.0), 0.0f, new Vec3(0.2, 0.0, 1.0), 0.45f, true
        );
        SablePhysicsCompat.RagdollPose pose2 = SablePhysicsCompat.startCrashRagdoll(
                null, truk2Id, new Vec3(10.0, 64.0, 14.0), 180.0f, new Vec3(0.2, 0.0, 1.0), 0.45f, false
        );

        assertTrue(Float.isFinite(pose1.pitchDeg()) && Float.isFinite(pose1.rollDeg()));
        assertTrue(Float.isFinite(pose2.pitchDeg()) && Float.isFinite(pose2.rollDeg()));
        assertTrue(Math.abs(pose1.pitchDeg()) < Math.abs(pose2.pitchDeg()),
                "Durable Truk 1 must experience less ragdoll pitch than Truk 2");

        // Step full ragdoll duration and verify no NaN and proper settling
        for (int i = 0; i < SablePhysicsCompat.RAGDOLL_DURATION_TICKS + 5; i++) {
            pose1 = SablePhysicsCompat.stepCrashRagdoll(truk1Id);
            pose2 = SablePhysicsCompat.stepCrashRagdoll(truk2Id);
            assertTrue(Float.isFinite(pose1.pitchDeg()) && Float.isFinite(pose1.rollDeg()) && Float.isFinite(pose1.bounceY()));
            assertTrue(Float.isFinite(pose2.pitchDeg()) && Float.isFinite(pose2.rollDeg()) && Float.isFinite(pose2.bounceY()));
            assertTrue(Float.isFinite(pose2.enginePitchDeg()) && Float.isFinite(pose2.engineRollDeg()));
        }

        SablePhysicsCompat.RagdollPose rest1 = SablePhysicsCompat.getRestingDamagedPose(true);
        SablePhysicsCompat.RagdollPose rest2 = SablePhysicsCompat.getRestingDamagedPose(false);
        assertTrue(Math.abs(rest1.rollDeg()) < Math.abs(rest2.rollDeg()),
                "Truk 1 resting roll must be much smaller than Truk 2 crooked stop");

        // Toggle ragdoll OFF via toggleRagdoll() (used by /zootycoon ragdol)
        boolean afterToggle = SablePhysicsCompat.toggleRagdoll();
        assertFalse(afterToggle);
        assertFalse(SablePhysicsCompat.isRagdollEnabled());
        assertEquals(0.0f, SablePhysicsCompat.getRestingDamagedPose(false).pitchDeg(), 0.001f);

        // Toggle back ON
        assertTrue(SablePhysicsCompat.toggleRagdoll());
        assertTrue(SablePhysicsCompat.isRagdollEnabled());
    }

    @Test
    @DisplayName("F26-3: Damaged truck models and textures exist and match Truk 1 durable vs Truk 2 dirty/dented spec")
    void testDamagedModelsAndTexturesExistAndMatchDurabilitySpec() throws Exception {
        assertNotNull(ZooItems.TRUK_1_DAMAGED_BODY_MODEL);
        assertNotNull(ZooItems.TRUK_2_DAMAGED_BODY_MODEL);

        ClassLoader cl = F26_TruckHardCrashSableRagdollTest.class.getClassLoader();
        assertNotNull(cl.getResource("assets/physical_vehicles/textures/vehicle/zil-130/body_damaged.png"));
        assertNotNull(cl.getResource("assets/physical_vehicles/textures/vehicle/zil-130_black/body_damaged.png"));
        assertNotNull(cl.getResource("assets/physical_vehicles/textures/vehicle/zil-130_black/cargo_damaged.png"));
        assertNotNull(cl.getResource("assets/zootycoon/models/item/truk_1_damaged_body_model.json"));
        assertNotNull(cl.getResource("assets/zootycoon/models/item/truk_2_damaged_body_model.json"));

        try (InputStream in1 = cl.getResourceAsStream("assets/physical_vehicles/models/vehicle/zil-130/body_damaged.json");
             InputStream in2 = cl.getResourceAsStream("assets/physical_vehicles/models/vehicle/zil-130_black/body_damaged.json")) {
            assertNotNull(in1);
            assertNotNull(in2);
            String json1 = new String(in1.readAllBytes(), StandardCharsets.UTF_8);
            String json2 = new String(in2.readAllBytes(), StandardCharsets.UTF_8);

            // Durable Truk 1 uses body_damaged for front nose but keeps clean cargo texture
            assertTrue(json1.contains("physical_vehicles:vehicle/zil-130/body_damaged"));
            assertTrue(json1.contains("\"physical_vehicles:vehicle/zil-130/cargo\""));

            // Heavily damaged Truk 2 uses both body_damaged and cargo_damaged
            assertTrue(json2.contains("physical_vehicles:vehicle/zil-130_black/body_damaged"));
            assertTrue(json2.contains("physical_vehicles:vehicle/zil-130_black/cargo_damaged"));
        }
    }
}
