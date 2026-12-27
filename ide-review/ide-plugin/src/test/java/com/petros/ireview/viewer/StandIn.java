package com.petros.ireview.viewer;

import java.awt.Color;
import java.util.List;

/** The colours and files the component tests use, with no IDE running. */
final class StandIn {

    private StandIn() {}

    static Palette palette(boolean dark) {
        return dark
            ? Palette.of(true, new Color(0x1E1F22), new Color(0xBCBEC4), new Color(0x2B2D30), new Color(0x393B40), new Color(0x868A91),
                new Color(0x548AF7), new Color(0x73BD79), new Color(0xF75464), new Color(0x294436), new Color(0x484A4A), new Color(0x3574F0))
            : Palette.of(false, Color.WHITE, new Color(0x080808), new Color(0xF7F8FA), new Color(0xEBECF0), new Color(0x6C707E),
                new Color(0x2F5EB9), new Color(0x067D17), new Color(0xC7222D), new Color(0xBEE6BE), new Color(0xD6D6D6), new Color(0x3574F0));
    }

    record File(String path, String status, int added, int removed, boolean quiet, String kind) implements FileTree.Item {
        static File of(String path, String status, int added, int removed) {
            return new File(path, status, added, removed, false, path.endsWith(".java") ? "class" : "");
        }
    }

    static List<File> files() {
        return List.of(
            File.of("shop/src/main/java/com/acme/shop/Cart.java", "M", 12, 3),
            File.of("shop/src/main/java/com/acme/shop/Checkout.java", "M", 40, 18),
            new File("shop/src/main/java/com/acme/shop/Price.java", "M", 0, 0, true, "record"),
            File.of("shop/src/main/java/com/acme/shop/pay/Gateway.java", "A", 88, 0),
            new File("shop/src/main/java/com/acme/shop/pay/Status.java", "A", 14, 0, false, "enum"),
            File.of("shop/src/main/java/com/acme/shop/legacy/OldPay.java", "D", 0, 61),
            File.of("shop/src/main/resources/application.yaml", "M", 2, 1),
            File.of("shop/src/test/java/com/acme/shop/CartTest.java", "M", 25, 4),
            File.of("README.md", "M", 6, 2),
            File.of("build.gradle.kts", "M", 1, 1),
            File.of("ui/src/components/basket.ts", "A", 31, 0));
    }
}
