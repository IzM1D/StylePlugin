import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33C.*;

/** GPU regression check using the actual HUD vertex shader and generated bitmaps. */
public class TestHudOrientation {
    private static final int WIDTH = 192, HEIGHT = 128;
    private static final String FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(location = 2) in vec4 vertexColor;
        layout(location = 3) in vec2 texCoord0;
        uniform sampler2D Sampler0;
        out vec4 fragColor;
        void main() {
            vec4 color = texture(Sampler0, texCoord0) * vertexColor;
            if (color.a < 0.1) discard;
            fragColor = color;
        }
        """;
    private static ZipFile client;
    private static int vertices;
    private static int texture;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected the Minecraft 26.3 client JAR");
        if (!glfwInit()) throw new IllegalStateException("Cannot initialize the offscreen graphics test");
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        long window = glfwCreateWindow(WIDTH, HEIGHT, "HUD orientation test", 0, 0);
        if (window == 0) { glfwTerminate(); throw new IllegalStateException("Cannot create a hidden OpenGL context"); }
        try (ZipFile jar = new ZipFile(args[0])) {
            client = jar;
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            glViewport(0, 0, WIDTH, HEIGHT);
            glDisable(GL_DITHER);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            String vertex = includes(Files.readString(Path.of("resource-pack/assets/minecraft/shaders/core/text.vsh")))
                .replace("#version 330", "#version 330\n#define IS_GUI");
            int fixed = program(vertex);
            String legacy = vertex.replace("vec2 corner = hudCorner(UV0);", """
                int cornerIndex = gl_VertexID % 4;
                vec2 corner = vec2(cornerIndex >= 2 ? 1.0 : 0.0,
                    cornerIndex == 1 || cornerIndex == 2 ? 1.0 : 0.0);
                """);
            if (legacy.equals(vertex)) throw new AssertionError("Cannot construct the old vertex-index control");
            int old = program(legacy);
            bindMatrices(fixed);
            bindMatrices(old);
            glBindVertexArray(glGenVertexArrays());
            vertices = glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER, vertices);
            int stride = 9 * Float.BYTES;
            glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
            glVertexAttribPointer(1, 4, GL_FLOAT, false, stride, 3 * Float.BYTES);
            glVertexAttribPointer(2, 2, GL_FLOAT, false, stride, 7 * Float.BYTES);
            for (int i = 0; i < 3; i++) glEnableVertexAttribArray(i);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, glGenBuffers());
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, new int[] {0, 1, 2, 2, 3, 0}, GL_STATIC_DRAW);
            texture = glGenTextures();
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);

            String[] assets = {"swordmaster", "trickster", "royalguard_3", "trickster_hit_2", "royalguard_4_hit_2"};
            int[][] origins = {{0, 0}, {6, 9}, {127, 127}, {11, 97}};
            int cases = 0;
            for (String asset : assets) {
                BufferedImage glyph = ImageIO.read(Path.of("resource-pack/assets/dmcstyles/textures/font/" + asset + ".png").toFile());
                byte[] expected = render(fixed, glyph, 0, 0, 0, 0, asset.contains("hit"));
                for (int[] origin : origins) for (int base = 0; base < 8; base++) for (int rotation = 0; rotation < 4; rotation++) {
                    byte[] actual = render(fixed, glyph, origin[0], origin[1], base, rotation, asset.contains("hit"));
                    int different = differences(expected, actual);
                    if (different > 4) throw new AssertionError(asset + ": orientation changed for base=" + base
                        + ", order=" + rotation + ", atlas=" + origin[0] + "," + origin[1] + ": " + different + " pixels");
                    cases++;
                }
            }
            BufferedImage arrow = ImageIO.read(Path.of("resource-pack/assets/dmcstyles/textures/font/trickster_hit_2.png").toFile());
            byte[] baseline = render(old, arrow, 6, 9, 0, 0, true);
            byte[] rotated = render(old, arrow, 6, 9, 1, 0, true);
            int oldDifference = differences(baseline, rotated);
            if (oldDifference < 100) throw new AssertionError("The old shader did not reproduce the rotation");
            System.out.println("PASS: " + cases + " GPU orientation cases matched across vertex offsets/orders and atlas placements;"
                + " old vertex-index control rotated (" + oldDifference + " changed pixels). Renderer: " + glGetString(GL_RENDERER));
        } finally {
            glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    private static byte[] render(int program, BufferedImage glyph, int atlasX, int atlasY, int base, int rotation, boolean animated) {
        ByteBuffer atlas = BufferUtils.createByteBuffer(256 * 256 * 4);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            int rgba = glyph.getRGB(x, y), offset = ((atlasY + y) * 256 + atlasX + x) * 4;
            atlas.put(offset, (byte) (rgba >> 16));
            atlas.put(offset + 1, (byte) (rgba >> 8));
            atlas.put(offset + 2, (byte) rgba);
            atlas.put(offset + 3, (byte) (rgba >>> 24));
        }
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 256, 256, 0, GL_RGBA, GL_UNSIGNED_BYTE, atlas);
        float[] data = new float[(base + 4) * 9];
        for (int i = 0; i < 4; i++) {
            int corner = (i + rotation) % 4;
            int x = corner >= 2 ? 1 : 0, y = corner == 1 || corner == 2 ? 1 : 0;
            int offset = (base + i) * 9;
            data[offset] = 24 + x * 64;
            data[offset + 1] = 24 + y * 64;
            data[offset + 3] = animated ? 253 / 255f : 254 / 255f;
            data[offset + 4] = animated ? 254 / 255f : 221 / 255f;
            data[offset + 5] = animated ? 2 / 255f : 72 / 255f;
            data[offset + 6] = 1;
            data[offset + 7] = (atlasX + (x == 0 ? .01f : 127.99f)) / 256;
            data[offset + 8] = (atlasY + (y == 0 ? .01f : 127.99f)) / 256;
        }
        glBindBuffer(GL_ARRAY_BUFFER, vertices);
        glBufferData(GL_ARRAY_BUFFER, data, GL_STREAM_DRAW);
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "Sampler0"), 0);
        glClearColor(.065f, .08f, .10f, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        glDrawElementsBaseVertex(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0, base);
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        glReadPixels(0, 0, WIDTH, HEIGHT, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        if (glGetError() != GL_NO_ERROR) throw new AssertionError("GPU draw failed");
        byte[] result = new byte[pixels.remaining()];
        pixels.get(result);
        return result;
    }

    private static void bindMatrices(int program) {
        ByteBuffer dynamic = BufferUtils.createByteBuffer(160);
        for (int offset : new int[] {0, 16}) for (int i = 0; i < 4; i++) dynamic.putFloat((offset + i * 5) * 4, 1);
        for (int i = 32; i < 36; i++) dynamic.putFloat(i * 4, 1);
        glBindBuffer(GL_UNIFORM_BUFFER, glGenBuffers());
        glBufferData(GL_UNIFORM_BUFFER, dynamic, GL_STATIC_DRAW);
        glUniformBlockBinding(program, glGetUniformBlockIndex(program, "DynamicTransforms"), 0);
        glBindBufferBase(GL_UNIFORM_BUFFER, 0, glGetInteger(GL_UNIFORM_BUFFER_BINDING));
        glBindBuffer(GL_UNIFORM_BUFFER, glGenBuffers());
        glBufferData(GL_UNIFORM_BUFFER, new float[] {2f / WIDTH, 0, 0, 0, 0, -2f / HEIGHT, 0, 0,
            0, 0, -1, 0, -1, 1, 0, 1}, GL_STATIC_DRAW);
        glUniformBlockBinding(program, glGetUniformBlockIndex(program, "Projection"), 1);
        glBindBufferBase(GL_UNIFORM_BUFFER, 1, glGetInteger(GL_UNIFORM_BUFFER_BINDING));
    }

    private static int program(String vertex) {
        int program = glCreateProgram();
        glAttachShader(program, compile(GL_VERTEX_SHADER, vertex));
        glAttachShader(program, compile(GL_FRAGMENT_SHADER, FRAGMENT));
        glLinkProgram(program);
        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) throw new AssertionError(glGetProgramInfoLog(program));
        return program;
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) throw new AssertionError(glGetShaderInfoLog(shader));
        return shader;
    }

    private static int differences(byte[] first, byte[] second) {
        int pixels = 0;
        for (int i = 0; i < first.length; i += 4) {
            for (int channel = 0; channel < 4; channel++) {
                if (Math.abs((first[i + channel] & 255) - (second[i + channel] & 255)) > 2) { pixels++; break; }
            }
        }
        return pixels;
    }

    private static String includes(String source) throws Exception {
        Matcher match = Pattern.compile("#include <minecraft:([^>]+)>").matcher(source);
        StringBuilder output = new StringBuilder();
        while (match.find()) {
            String path = "assets/minecraft/shaders/include/" + match.group(1);
            try (var stream = client.getInputStream(client.getEntry(path))) {
                match.appendReplacement(output, Matcher.quoteReplacement(includes(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))));
            }
        }
        match.appendTail(output);
        return output.toString();
    }
}
