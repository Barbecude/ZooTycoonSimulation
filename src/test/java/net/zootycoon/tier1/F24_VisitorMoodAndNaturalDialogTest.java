package net.zootycoon.tier1;

import net.zootycoon.TestHelper;
import net.zootycoon.entity.ZooVisitorEntity;
import net.zootycoon.util.ZooTranslations;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Tier 1 - F24: Visitor Angry Mood, Out of Stock, and Natural Dialogs")
public class F24_VisitorMoodAndNaturalDialogTest {

    @BeforeAll
    static void setup() {
        TestHelper.ensureMinecraftBootstrapped();
    }

    @Test
    @DisplayName("Both id_id and en_us contain role-specific rude_cashier and out_of_stock variants")
    void testRoleVariantsAndExactStrings() {
        Map<String, String> id = TestHelper.getIdLang();
        Map<String, String> en = TestHelper.getEnLang();

        List<String> requiredKeys = List.of(
                "zootycoon.dialog.visitor.feedback.rude_cashier",
                "zootycoon.dialog.visitor.feedback.rude_cashier.ticket.1",
                "zootycoon.dialog.visitor.feedback.rude_cashier.ticket.2",
                "zootycoon.dialog.visitor.feedback.rude_cashier.ticket.3",
                "zootycoon.dialog.visitor.feedback.rude_cashier.ticket.4",
                "zootycoon.dialog.visitor.feedback.rude_cashier.drink.1",
                "zootycoon.dialog.visitor.feedback.rude_cashier.drink.2",
                "zootycoon.dialog.visitor.feedback.rude_cashier.drink.3",
                "zootycoon.dialog.visitor.feedback.rude_cashier.drink.4",
                "zootycoon.dialog.visitor.feedback.rude_cashier.burger.1",
                "zootycoon.dialog.visitor.feedback.rude_cashier.burger.2",
                "zootycoon.dialog.visitor.feedback.rude_cashier.burger.3",
                "zootycoon.dialog.visitor.feedback.rude_cashier.burger.4",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.1",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.2",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.3",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.4",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.5",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.6",
                "zootycoon.dialog.visitor.feedback.rude_cashier.generic.7",
                "zootycoon.dialog.visitor.feedback.out_of_stock",
                "zootycoon.dialog.visitor.feedback.out_of_stock.drink.1",
                "zootycoon.dialog.visitor.feedback.out_of_stock.drink.2",
                "zootycoon.dialog.visitor.feedback.out_of_stock.drink.3",
                "zootycoon.dialog.visitor.feedback.out_of_stock.burger.1",
                "zootycoon.dialog.visitor.feedback.out_of_stock.burger.2",
                "zootycoon.dialog.visitor.feedback.out_of_stock.burger.3"
        );

        for (String key : requiredKeys) {
            assertTrue(id.containsKey(key) && !id.get(key).isBlank(), "Missing id_id key: " + key);
            assertTrue(en.containsKey(key) && !en.get(key).isBlank(), "Missing en_us key: " + key);
            assertTrue(ZooTranslations.has(key), "ZooTranslations missing key: " + key);
        }

        assertEquals("Haus banget gua tempat minuman pada abis",
                id.get("zootycoon.dialog.visitor.feedback.out_of_stock.drink.1"));
        assertEquals("Lapar banget gue, burger nya abis hadehhh",
                id.get("zootycoon.dialog.visitor.feedback.out_of_stock.burger.1"));
        assertNotEquals("Kasirnya judes dan tidak ramah gara-gara gajinya telat dibayar!",
                id.get("zootycoon.dialog.visitor.feedback.rude_cashier"));
        assertEquals("Kok kasirnya galak banget? Kita kan cuma mau beli tiket.",
                id.get("zootycoon.dialog.visitor.feedback.rude_cashier.ticket.1"));
        assertNotEquals(
                id.get("zootycoon.dialog.visitor.feedback.rude_cashier.drink.1"),
                id.get("zootycoon.dialog.visitor.feedback.rude_cashier.burger.1"));
    }

    @Test
    @DisplayName("Visitor mood preservation, out-of-stock trigger, and cashier role forwarding exist")
    void testVisitorAndCashierLogicIntegrity() throws Exception {
        String visitorSrc = Files.readString(
                Path.of("src/main/java/net/zootycoon/entity/ZooVisitorEntity.java"),
                StandardCharsets.UTF_8);
        String cashierSrc = Files.readString(
                Path.of("src/main/java/net/zootycoon/entity/ZooCashierEntity.java"),
                StandardCharsets.UTF_8);

        assertTrue(visitorSrc.contains("keepAngryComplaintMood"),
                "updateMood should preserve ANGRY mood while walking/consuming after RUDE_CASHIER or OUT_OF_STOCK");
        assertTrue(visitorSrc.contains("triggerOutOfStockComplaint(\"DRINK\")"),
                "Dissatisfaction check should trigger drink-specific OUT_OF_STOCK");
        assertTrue(visitorSrc.contains("triggerOutOfStockComplaint(\"BURGER\")"),
                "Dissatisfaction check should trigger burger-specific OUT_OF_STOCK");
        assertTrue(visitorSrc.contains("getContextualFeedback()"),
                "Visitor should send role-contextual feedback to dialog screen");
        assertTrue(cashierSrc.contains("onServedByUnderpaidCashier(sLevel, this.ownerUuid, this.getCashierRole())"),
                "Cashier should pass its role when triggering unpaid customer complaint");
        assertNotNull(ZooVisitorEntity.VisitorComplaint.RUDE_CASHIER.getFeedback());
        assertNotNull(ZooVisitorEntity.VisitorComplaint.OUT_OF_STOCK.getFeedback());
    }
}
