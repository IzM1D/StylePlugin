package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class StyleHudTransitionTest {
    @Test void firstSelectionAndSwitchingOffRemainImmediate() {
        var transition = new StyleHudTransition();
        transition.switchStyle(Style.OFF, Style.SWORDMASTER, 0, 100);
        assertEquals(StyleHud.render(Style.SWORDMASTER, 0), transition.render(Style.SWORDMASTER, 0, 100));
        transition.switchStyle(Style.SWORDMASTER, Style.TRICKSTER, 0, 101);
        transition.switchStyle(Style.TRICKSTER, Style.OFF, 0, 102);
        assertEquals(Component.empty(), transition.render(Style.OFF, 0, 102));
    }

    @Test void outgoingRoyalguardKeepsItsChargeWhileTheNewLetterPops() {
        var transition = new StyleHudTransition();
        transition.switchStyle(Style.ROYALGUARD, Style.SWORDMASTER, 3, 100);
        var layers = transition.render(Style.SWORDMASTER, 0, 102).children();
        assertEquals(2, layers.size());
        assertEquals(Key.key("dmcstyles:royalguard_3"), layers.getFirst().font());
        assertEquals(Key.key("dmcstyles:swordmaster_hit_2"), layers.getLast().font());
        assertNotEquals(layers.getFirst().color(), transition.render(Style.SWORDMASTER, 0, 104).children().getFirst().color());
        assertEquals(1, transition.render(Style.SWORDMASTER, 0, 106).children().size());
        assertEquals(StyleHud.render(Style.SWORDMASTER, 0), transition.render(Style.SWORDMASTER, 0, 110));
    }

    @Test void rapidSwitchKeepsOnlyTheLatestTwoLettersAndPreservesTheOutgoingSize() {
        var transition = new StyleHudTransition();
        transition.switchStyle(Style.SWORDMASTER, Style.TRICKSTER, 0, 100);
        transition.switchStyle(Style.TRICKSTER, Style.ROYALGUARD, 2, 102);
        var layers = transition.render(Style.ROYALGUARD, 2, 102).children();
        assertEquals(2, layers.size());
        assertEquals(Key.key("dmcstyles:trickster"), layers.getFirst().font());
        assertEquals(16 + 2 * 8, layers.getFirst().color().blue());
        assertEquals(Key.key("dmcstyles:royalguard_2"), layers.getLast().font());
        assertEquals(StyleHud.render(Style.ROYALGUARD, 2), transition.render(Style.ROYALGUARD, 2, 112));
    }

    @Test void chargeChangesDoNotRestartTheTransitionAndClearDropsEveryLayer() {
        var transition = new StyleHudTransition();
        transition.switchStyle(Style.SWORDMASTER, Style.ROYALGUARD, 0, 100);
        var incoming = transition.render(Style.ROYALGUARD, 1, 103).children().getLast();
        assertEquals(Key.key("dmcstyles:royalguard_1_hit_3"), incoming.font());
        assertEquals(3, incoming.color().blue());
        assertEquals(StyleHud.render(Style.ROYALGUARD, 4), transition.render(Style.ROYALGUARD, 4, 110));
        transition.switchStyle(Style.ROYALGUARD, Style.TRICKSTER, 4, 111);
        transition.clear();
        assertEquals(StyleHud.render(Style.TRICKSTER, 0), transition.render(Style.TRICKSTER, 0, 112));
    }

    @Test void burstAppearsOnlyAroundImpactAndDoesNotLeaveAnExtraLayer() {
        var transition = new StyleHudTransition();
        transition.switchStyle(Style.SWORDMASTER, Style.TRICKSTER, 0, 100);
        assertEquals(Key.key("dmcstyles:trickster"), transition.render(Style.TRICKSTER, 0, 100).children().getLast().font());
        for (int frame = 1; frame <= 5; frame++) {
            var layers = transition.render(Style.TRICKSTER, 0, 100 + frame).children();
            assertEquals(2, layers.size());
            assertEquals(Key.key("dmcstyles:trickster_hit_" + frame), layers.getLast().font());
        }
        var after = transition.render(Style.TRICKSTER, 0, 106);
        assertEquals(1, after.children().size());
        assertEquals(Key.key("dmcstyles:trickster"), after.children().getLast().font());
        transition.switchStyle(Style.TRICKSTER, Style.ROYALGUARD, 4, 107);
        var interrupted = transition.render(Style.ROYALGUARD, 4, 107).children();
        assertEquals(Key.key("dmcstyles:trickster"), interrupted.getFirst().font());
        transition.clear();
        assertEquals(StyleHud.render(Style.ROYALGUARD, 4), transition.render(Style.ROYALGUARD, 4, 108));
    }

    @Test void everyImpactFrameSentByThePluginHasAMatchingPackFontAndBitmap() throws Exception {
        for (Style style : new Style[] {Style.SWORDMASTER, Style.TRICKSTER, Style.ROYALGUARD}) {
            for (int charge = 0; charge <= 4; charge++) for (int frame = 1; frame <= 5; frame++) {
                var key = StyleHud.renderIncoming(style, charge, frame).font();
                var path = java.nio.file.Path.of("resource-pack/assets", key.namespace(), "font", key.value() + ".json");
                var definition = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
                var bitmap = definition.getAsJsonArray("providers").get(1).getAsJsonObject();
                assertEquals(style == Style.SWORDMASTER ? "S" : style == Style.TRICKSTER ? "T" : "R",
                    bitmap.getAsJsonArray("chars").get(0).getAsString());
                String[] texture = bitmap.get("file").getAsString().split(":", 2);
                var image = javax.imageio.ImageIO.read(java.nio.file.Path.of("resource-pack/assets", texture[0], "textures", texture[1]).toFile());
                assertNotNull(image);
                assertEquals(128, image.getWidth());
                assertEquals(128, image.getHeight());
                assertTrue(image.getColorModel().hasAlpha());
            }
        }
    }

    @Test void everyHudBitmapHasInvisibleCornerTagsIndependentOfTheVertexNumber() throws Exception {
        try (var files = java.nio.file.Files.list(java.nio.file.Path.of("resource-pack/assets/dmcstyles/textures/font"))) {
            for (var file : files.filter(path -> path.toString().endsWith(".png")).toList()) {
                var image = javax.imageio.ImageIO.read(file.toFile());
                int right = image.getWidth() - 1, bottom = image.getHeight() - 1;
                assertEquals(0x010000FF, image.getRGB(0, 0), file + " top left");
                assertEquals(0x0100FFFF, image.getRGB(0, bottom), file + " bottom left");
                assertEquals(0x01FFFFFF, image.getRGB(right, bottom), file + " bottom right");
                assertEquals(0x01FF00FF, image.getRGB(right, 0), file + " top right");
            }
        }
    }
}
