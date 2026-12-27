import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.util.ShaderCompileException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;

/** Uses Minecraft 26.3's actual shader compiler, including its Vulkan SPIR-V frontend. */
public class ValidateHudShader {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) throw new IllegalArgumentException("Usage: ValidateHudShader.java <client.jar> [resource-pack]");
        Path pack = Path.of(args.length >= 2 ? args[1] : "resource-pack");
        // Only device hints are read by GlslCompiler. No window, GPU or game session is started.
        var hints = new HintsAndWorkarounds(false, false, false, false);
        var info = new DeviceInfo("HUD validation", "", "", true, "validation", 1,
            null, null, Set.of(), hints, DeviceType.values()[0]);
        GpuDevice device = (GpuDevice) Proxy.newProxyInstance(GpuDevice.class.getClassLoader(),
            new Class<?>[] {GpuDevice.class}, (proxy, method, parameters) -> {
                if (method.getName().equals("getDeviceInfo")) return info;
                throw new UnsupportedOperationException(method.getName());
            });
        var deviceField = RenderSystem.class.getDeclaredField("DEVICE");
        deviceField.setAccessible(true);
        deviceField.set(null, device);

        try (var source = new PackSource(Path.of(args[0]), pack)) {
            // Font metadata can reject a resource pack even when its shaders compile.
            int providerCount = 0;
            try (var fonts = Files.list(pack.resolve("assets/dmcstyles/font"))) {
                for (Path font : fonts.filter(path -> path.toString().endsWith(".json")).toList()) {
                    var definition = com.google.gson.JsonParser.parseString(Files.readString(font)).getAsJsonObject();
                    for (var provider : definition.getAsJsonArray("providers")) {
                        net.minecraft.client.gui.font.providers.GlyphProviderDefinition.MAP_CODEC.codec()
                            .parse(com.mojang.serialization.JsonOps.INSTANCE, provider).getOrThrow();
                        providerCount++;
                    }
                }
            }
            System.out.println("PASS: " + providerCount + " font providers decoded by Minecraft's font codec.");
            String vertex = source.getShader(Identifier.parse("minecraft:core/text"), ShaderType.VERTEX);
            String fragment = source.getShader(Identifier.parse("minecraft:core/text"), ShaderType.FRAGMENT);
            Set<Set<String>> variants = Set.of(Set.of("IS_GUI"), Set.of("IS_GUI", "IS_GRAYSCALE"),
                Set.of(), Set.of("IS_SEE_THROUGH"), Set.of("IS_SEE_THROUGH", "IS_GRAYSCALE"));
            int checked = 0;
            for (boolean zeroToOne : new boolean[] {false, true}) {
                try (var compiler = new GlslCompiler(zeroToOne, true)) {
                    for (Set<String> flags : variants) {
                        var defines = new ShaderDefines(Map.of(), flags);
                        try (var vs = compiler.compileToSpv("minecraft:core/text", vertex, ShaderType.VERTEX, defines, source);
                             var fs = compiler.compileToSpv("minecraft:core/text", fragment, ShaderType.FRAGMENT, defines, source)) {
                            // Reflection also validates that the emitted SPIR-V can be consumed.
                            vs.reflect();
                            fs.reflect();
                            checked++;
                        }
                    }
                    // Negative control: the previous implementation must fail like the user's log.
                    boolean rejected = false;
                    String oldBuiltin = vertex.replace("void main() {", "void main() { int oldIndex = gl_VertexID % 4;");
                    try (var old = compiler.compileToSpv("old-text.vsh", oldBuiltin,
                        ShaderType.VERTEX, new ShaderDefines(Map.of(), Set.of("IS_GUI")), source)) {
                        throw new AssertionError("Expected the old OpenGL builtin to be rejected");
                    } catch (ShaderCompileException expected) {
                        if (!expected.getMessage().contains("gl_VertexID")) throw expected;
                        rejected = true;
                    }
                    if (!rejected) throw new AssertionError("Negative control did not reproduce the original failure");
                }
            }
            System.out.println("PASS: " + checked + " shader pairs compiled/reflected by Minecraft GlslCompiler; old gl_VertexID failure reproduced.");
        }
    }

    private static final class PackSource implements ShaderSource {
        private final ZipFile client;
        private final Path pack;
        private final Map<Identifier, CachedIncludeSource> includes = new HashMap<>();

        PackSource(Path jar, Path pack) throws Exception {
            client = new ZipFile(jar.toFile());
            this.pack = pack;
        }

        private String read(String path) {
            try {
                Path override = pack.resolve(path);
                if (Files.isRegularFile(override)) return Files.readString(override);
                var entry = client.getEntry(path);
                if (entry == null) throw new IllegalArgumentException("Missing resource " + path);
                try (var stream = client.getInputStream(entry)) {
                    return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (Exception ex) { throw new IllegalStateException(path, ex); }
        }

        @Override public String getShader(Identifier id, ShaderType type) {
            return read("assets/" + id.getNamespace() + "/shaders/" + id.getPath()
                + (type == ShaderType.VERTEX ? ".vsh" : ".fsh"));
        }

        @Override public CachedIncludeSource getInclude(Identifier id) {
            return includes.computeIfAbsent(id, key -> CachedIncludeSource.create(key,
                read("assets/" + key.getNamespace() + "/shaders/include/" + key.getPath())));
        }

        @Override public void close() {
            includes.values().forEach(CachedIncludeSource::close);
            try { client.close(); } catch (Exception ex) { throw new IllegalStateException(ex); }
        }
    }
}
