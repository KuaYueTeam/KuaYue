package cn.kycraft.kuayue.overhead_line.client;

import org.junit.jupiter.api.Test;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pixel-level check of the two shared-depth preview passes and the premultiplied composite.
 * Uses the same layer order and inactive opacity as {@link CompositeSupportPreview}.
 */
class CompositeSupportPreviewGlTest {
    private static final int SIZE = 64;
    private static final float INACTIVE_OPACITY = .35f;
    private static final int TL = pixelIndex(SIZE / 4, SIZE * 3 / 4);
    private static final int TR = pixelIndex(SIZE * 3 / 4, SIZE * 3 / 4);
    private static final int BL = pixelIndex(SIZE / 4, SIZE / 4);
    private static final int BR = pixelIndex(SIZE * 3 / 4, SIZE / 4);

    private static int pixelIndex(int x, int y) {
        return x + y * SIZE;
    }

    @Test
    void bothPassesWritePixelsAndShareDepthThroughComposite() throws Exception {
        var layers = CompositeSupportPreview.layers(0, INACTIVE_OPACITY);
        var active = layers.get(0);
        var inactive = layers.get(1);
        assertEquals(0, active.arm());
        assertFalse(active.translucent());
        assertEquals(1, inactive.arm());
        assertTrue(inactive.translucent());
        assertEquals(INACTIVE_OPACITY, inactive.opacity());

        boolean glfw = GLFW.glfwInit();
        assumeTrue(glfw, "OpenGL unavailable; skipping pixel check");
        long window = 0;
        int program = 0, vao = 0, vbo = 0, white = 0;
        int fboA = 0, fboB = 0, textureA = 0, textureB = 0, depth = 0;
        try {
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
            window = GLFW.glfwCreateWindow(SIZE, SIZE, "composite-preview-test", 0, 0);
            assumeTrue(window != 0, "OpenGL window unavailable; skipping pixel check");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();

            program = linkProgram();
            vao = GL30.glGenVertexArrays();
            vbo = GL15.glGenBuffers();
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            int stride = 9 * Float.BYTES;
            GL20.glEnableVertexAttribArray(0);
            GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, stride, 0);
            GL20.glEnableVertexAttribArray(1);
            GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, stride, 3 * Float.BYTES);
            GL20.glEnableVertexAttribArray(2);
            GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, stride, 5 * Float.BYTES);
            GL30.glBindVertexArray(0);

            white = createWhiteTexture();
            textureA = createColorTexture();
            textureB = createColorTexture();
            depth = createDepthTexture();
            fboA = createFramebuffer(textureA, depth);
            fboB = createFramebuffer(textureB, depth);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL20.glUseProgram(program);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "Sampler0"), 0);
            GL20.glUniform4f(GL20.glGetUniformLocation(program, "ColorModulator"), 1, 1, 1, 1);
            setIdentityMatrices(program);

            // Active pass into A: opaque red, near on top-left and far on bottom-left.
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboA);
            GL11.glViewport(0, 0, SIZE, SIZE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(true);
            GL11.glClearColor(0, 0, 0, 0);
            GL11.glClearDepth(1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            drawQuad(program, vao, vbo, white, -1, 0, 0, 1, -.5f, 1, 0, 0, 1);
            drawQuad(program, vao, vbo, white, -1, -1, 0, 0, .5f, 1, 0, 0, 1);
            assertPixel(fboA, TL, 255, 0, 0, 255, "active near");
            assertPixel(fboA, BL, 255, 0, 0, 255, "active far");
            assertPixel(fboA, TR, 0, 0, 0, 0, "active empty right");

            // Inactive pass into B with A's depth still attached and color-only clear.
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboB);
            GL11.glViewport(0, 0, SIZE, SIZE);
            GL11.glDepthMask(false);
            GL11.glClearColor(0, 0, 0, 0);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            // Far faded arm behind the near opaque arm must fail the shared depth test.
            drawQuad(program, vao, vbo, white, -1, 0, 0, 1, .5f, 0, 1, 0, 1);
            // Near faded arm passes over empty right half and over the far opaque arm.
            drawQuad(program, vao, vbo, white, 0, 0, 1, 1, -.5f, 0, 1, 0, 1);
            drawQuad(program, vao, vbo, white, -1, -1, 0, 0, -.5f, 0, 1, 0, 1);
            assertPixel(fboB, TL, 0, 0, 0, 0, "occluded inactive pass wrote no pixel");
            assertPixel(fboB, TR, 0, 255, 0, 255, "inactive near on empty half");
            assertPixel(fboB, BL, 0, 255, 0, 255, "inactive near over far active");
            assertPixel(fboB, BR, 0, 0, 0, 0, "inactive empty bottom-right");

            // Composite B over A with premultiplied alpha using the inactive pass opacity.
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboA);
            GL11.glViewport(0, 0, SIZE, SIZE);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            drawQuad(program, vao, vbo, textureB, -1, -1, 1, 1, 0, inactive.opacity(), inactive.opacity(),
                    inactive.opacity(), inactive.opacity());
            assertPixel(fboA, TL, 255, 0, 0, 255, "near active occludes far faded");
            assertPixel(fboA, TR, 0, 89, 0, 89, "faded near over empty");
            assertPixel(fboA, BL, 166, 89, 0, 255, "faded near covers far active");
            assertPixel(fboA, BR, 0, 0, 0, 0, "empty quadrant stays empty");

            // The registered preview shader has no alpha cutoff: a glue face at ~0.0625 alpha
            // (texture 0.18 * vertex 0.35) must still produce visible output.
            int faint = createTexture(new byte[]{(byte) 255, 64, 64, 46});
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fboA);
            GL11.glViewport(0, 0, SIZE, SIZE);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(false);
            GL11.glClearColor(0, 0, 0, 0);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            drawQuad(program, vao, vbo, faint, -1, -1, 1, 1, 0, .35f, .35f, .35f, .35f);
            assertPixel(fboA, TL, 89, 22, 22, 16, "continuous alpha keeps a 0.063-alpha face visible");

            // The real vanilla position_tex_color fragment shader discards that same face (<0.1).
            String vanillaPath = "assets/minecraft/shaders/core/position_tex_color.fsh";
            if (CompositeSupportPreviewGlTest.class.getClassLoader().getResource(vanillaPath) != null) {
                int vanilla = linkProgram(resource("assets/kuayue/shaders/core/overhead_preview_alpha.vsh"),
                        resource(vanillaPath));
                GL20.glUseProgram(vanilla);
                GL20.glUniform1i(GL20.glGetUniformLocation(vanilla, "Sampler0"), 0);
                GL20.glUniform4f(GL20.glGetUniformLocation(vanilla, "ColorModulator"), 1, 1, 1, 1);
                setIdentityMatrices(vanilla);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                drawQuad(vanilla, vao, vbo, faint, -1, -1, 1, 1, 0, .35f, .35f, .35f, .35f);
                assertPixel(fboA, TL, 0, 0, 0, 0, "vanilla alpha threshold discards the faded face");
                GL20.glDeleteProgram(vanilla);
                GL20.glUseProgram(program);
            }
            GL11.glDeleteTextures(faint);
        } finally {
            if (window != 0) {
                if (vao != 0) GL30.glDeleteVertexArrays(vao);
                if (vbo != 0) GL15.glDeleteBuffers(vbo);
                if (program != 0) GL20.glDeleteProgram(program);
                if (white != 0) GL11.glDeleteTextures(white);
                if (textureA != 0) GL11.glDeleteTextures(textureA);
                if (textureB != 0) GL11.glDeleteTextures(textureB);
                if (depth != 0) GL11.glDeleteTextures(depth);
                if (fboA != 0) GL30.glDeleteFramebuffers(fboA);
                if (fboB != 0) GL30.glDeleteFramebuffers(fboB);
                GLFW.glfwDestroyWindow(window);
            }
            if (glfw) GLFW.glfwTerminate();
        }
    }

    private static void setIdentityMatrices(int program) {
        float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "ModelViewMat"), false, identity);
        GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program, "ProjMat"), false, identity);
    }

    private static void drawQuad(int program, int vao, int vbo, int texture,
                                 float x0, float y0, float x1, float y1,
                                 float z, float r, float g, float b, float a) {
        float[] vertices = {
                x0, y0, z, 0, 0, r, g, b, a,
                x1, y0, z, 1, 0, r, g, b, a,
                x1, y1, z, 1, 1, r, g, b, a,
                x0, y0, z, 0, 0, r, g, b, a,
                x1, y1, z, 1, 1, r, g, b, a,
                x0, y1, z, 0, 1, r, g, b, a,
        };
        GL20.glUseProgram(program);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertices, GL15.GL_DYNAMIC_DRAW);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6);
        GL30.glBindVertexArray(0);
    }

    private static void assertPixel(int framebuffer, int index, int r, int g, int b, int a, String message) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        var pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(index % SIZE, index / SIZE, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        assertEquals(r, pixel.get(0) & 255, 3, message + " red");
        assertEquals(g, pixel.get(1) & 255, 3, message + " green");
        assertEquals(b, pixel.get(2) & 255, 3, message + " blue");
        assertEquals(a, pixel.get(3) & 255, 3, message + " alpha");
    }

    private static String resource(String path) throws Exception {
        try (var stream = CompositeSupportPreviewGlTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream, "missing test resource " + path);
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static int linkProgram() throws Exception {
        return linkProgram(resource("assets/kuayue/shaders/core/overhead_preview_alpha.vsh"),
                resource("assets/kuayue/shaders/core/overhead_preview_alpha.fsh"));
    }

    private static int linkProgram(String vertexSource, String fragmentSource) {
        int vertex = compile(GL20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compile(GL20.GL_FRAGMENT_SHADER, fragmentSource);
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertex);
        GL20.glAttachShader(program, fragment);
        GL20.glBindAttribLocation(program, 0, "Position");
        GL20.glBindAttribLocation(program, 1, "UV0");
        GL20.glBindAttribLocation(program, 2, "Color");
        GL20.glLinkProgram(program);
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        assertEquals(GL20.GL_TRUE, GL20.glGetProgrami(program, GL20.GL_LINK_STATUS),
                GL20.glGetProgramInfoLog(program));
        return program;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        assertEquals(GL20.GL_TRUE, GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS),
                GL20.glGetShaderInfoLog(shader));
        return shader;
    }

    private static int createWhiteTexture() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 1, 1, 0, GL11.GL_RGBA,
                GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(4).put(new byte[]{-1, -1, -1, -1}).flip());
        return texture;
    }

    private static int createTexture(byte[] rgba) {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 1, 1, 0, GL11.GL_RGBA,
                GL11.GL_UNSIGNED_BYTE, BufferUtils.createByteBuffer(4).put(rgba).flip());
        return texture;
    }

    private static int createColorTexture() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, SIZE, SIZE, 0, GL11.GL_RGBA,
                GL11.GL_UNSIGNED_BYTE, 0L);
        return texture;
    }

    private static int createDepthTexture() {
        int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, SIZE, SIZE, 0,
                GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, 0L);
        return texture;
    }

    private static int createFramebuffer(int colorTexture, int depthTexture) {
        int framebuffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, colorTexture, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, depthTexture, 0);
        assertEquals(GL30.GL_FRAMEBUFFER_COMPLETE, GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER));
        return framebuffer;
    }
}
