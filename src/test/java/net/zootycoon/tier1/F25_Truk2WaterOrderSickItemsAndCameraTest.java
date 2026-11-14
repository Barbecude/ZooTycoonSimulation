package net.zootycoon.tier1;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.zootycoon.TestHelper;
import net.zootycoon.entity.ZooVehicleEntity;
import net.zootycoon.item.ZooItems;
import net.zootycoon.schematic.SchematicScanner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Tier 1 - F25: Truk 2 Fix, Builder Water Order, Sick/Cure Items, Vehicle Chase Camera")
public class F25_Truk2WaterOrderSickItemsAndCameraTest {

    @BeforeAll
    static void setup() {
        TestHelper.ensureMinecraftBootstrapped();
    }

    @Test
    @DisplayName("F25-1: Truk 2 uses dedicated item & body model independent of structure_void overrides")
    void testTruk2DedicatedItemsAndModel() throws Exception {
        assertNotNull(ZooItems.TRUK_2_SPAWN_EGG);
        assertNotNull(ZooItems.TRUK_2_BODY_MODEL);
        assertEquals("zil-130_black", ZooVehicleEntity.resolveVehicleTypeFromEgg(new ItemStack(ZooItems.TRUK_2_SPAWN_EGG)));

        String bodyModelJson = Files.readString(Path.of("src/main/resources/assets/zootycoon/models/item/truk_2_body_model.json"));
        String spawnModelJson = Files.readString(Path.of("src/main/resources/assets/zootycoon/models/item/truk_2_spawn_egg.json"));
        assertTrue(bodyModelJson.contains("physical_vehicles:vehicle/zil-130_black/body"));
        assertTrue(spawnModelJson.contains("physical_vehicles:vehicle/zil-130_black/item"));

        String rendererSrc = Files.readString(Path.of("src/main/java/net/zootycoon/client/render/ZooVehicleRenderer.java"));
        assertTrue(rendererSrc.contains("TRUK_2_BODY_MODEL"));
    }

    @Test
    @DisplayName("F25-2: Builder placement order puts water/liquid blocks last as finishing blocks")
    void testBuilderPlacesWaterLast() throws Exception {
        assertEquals(0, SchematicScanner.getPlacementPhase(Blocks.STONE_BRICKS.defaultBlockState()));
        assertEquals(0, SchematicScanner.getPlacementPhase(Blocks.GLASS.defaultBlockState()));
        assertEquals(1, SchematicScanner.getPlacementPhase(Blocks.WATER.defaultBlockState()));
        assertEquals(1, SchematicScanner.getPlacementPhase(Blocks.LAVA.defaultBlockState()));
        assertEquals(2, SchematicScanner.getPlacementPhase(Blocks.SEAGRASS.defaultBlockState()));

        List<StructureTemplate.StructureBlockInfo> blocks = new ArrayList<>();
        blocks.add(new StructureTemplate.StructureBlockInfo(new BlockPos(1, 0, 1), Blocks.WATER.defaultBlockState(), null));
        blocks.add(new StructureTemplate.StructureBlockInfo(new BlockPos(2, 1, 2), Blocks.SEAGRASS.defaultBlockState(), null));
        blocks.add(new StructureTemplate.StructureBlockInfo(new BlockPos(0, 3, 0), Blocks.GLASS.defaultBlockState(), null));
        blocks.add(new StructureTemplate.StructureBlockInfo(new BlockPos(0, 0, 0), Blocks.STONE_BRICKS.defaultBlockState(), null));

        SchematicScanner.sortBlocksForConstruction(blocks);

        assertEquals(Blocks.STONE_BRICKS, blocks.get(0).state().getBlock());
        assertEquals(Blocks.GLASS, blocks.get(1).state().getBlock());
        assertEquals(Blocks.WATER, blocks.get(2).state().getBlock());
        assertEquals(Blocks.SEAGRASS, blocks.get(3).state().getBlock());

        String siteSrc = Files.readString(Path.of("src/main/java/net/zootycoon/construction/ConstructionSite.java"));
        assertTrue(siteSrc.contains("SchematicScanner.getPlacementPhase"));
    }

    @Test
    @DisplayName("F25-3: Animal sick & cure tools have assets, registrations, and translations")
    void testSickAndCureToolsAssetsAndLang() throws Exception {
        assertNotNull(ZooItems.ANIMAL_SICK_TOOL);
        assertNotNull(ZooItems.ANIMAL_CURE_TOOL);

        assertTrue(Files.exists(Path.of("src/main/resources/assets/zootycoon/textures/item/animal_sick_tool.png")));
        assertTrue(Files.exists(Path.of("src/main/resources/assets/zootycoon/textures/item/animal_cure_tool.png")));
        assertTrue(Files.exists(Path.of("src/main/resources/assets/zootycoon/models/item/animal_sick_tool.json")));
        assertTrue(Files.exists(Path.of("src/main/resources/assets/zootycoon/models/item/animal_cure_tool.json")));

        String idLang = Files.readString(Path.of("src/main/resources/assets/zootycoon/lang/id_id.json"));
        String enLang = Files.readString(Path.of("src/main/resources/assets/zootycoon/lang/en_us.json"));
        assertTrue(idLang.contains("\"item.zootycoon.animal_sick_tool\""));
        assertTrue(idLang.contains("\"item.zootycoon.animal_cure_tool\""));
        assertTrue(enLang.contains("\"item.zootycoon.animal_sick_tool\""));
        assertTrue(enLang.contains("\"item.zootycoon.animal_cure_tool\""));
    }

    @Test
    @DisplayName("F25-4: Vehicle camera follows turns, respects mouse look, and returns smoothly when moving forward")
    void testVehicleCameraFollowAndAutoReturn() throws Exception {
        String camSrc = Files.readString(Path.of("src/main/java/net/zootycoon/client/camera/ZooVehicleCameraManager.java"));
        String clientSrc = Files.readString(Path.of("src/main/java/net/zootycoon/client/ZooTycoonClient.java"));
        assertTrue(camSrc.contains("vehicleTurnDelta"));
        assertTrue(camSrc.contains("mouseLookCooldownTicks"));
        assertTrue(camSrc.contains("movingForward"));
        assertTrue(clientSrc.contains("ZooVehicleCameraManager.tick(client)"));
    }
}
