package com.fujimonitor.monitor.render

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Consumer of decoded frames; implementations never decode or own a source. */
interface FrameRenderer {
    fun render(frame: PreviewFrame)
}

/**
 * Draws decoded `ARGB_8888` frames on a `GLSurfaceView`.
 *
 * A single texture is re-uploaded with the newest frame on the GL thread. `render` only publishes
 * that frame and asks the surface for another draw, so callers may deliver frames from any thread
 * (the shared flow is collected on `Dispatchers.Default`). Geometry comes from [FrameGeometry] so
 * the picture, tap mapping and overlay tools agree on the same rectangle.
 */
class GlFrameRenderer : GLSurfaceView.Renderer, FrameRenderer {

    @Volatile
    private var pendingFrame: PreviewFrame? = null

    @Volatile
    private var displayedRect: Rect = Rect(0f, 0f, 0f, 0f)

    @Volatile
    private var surface: GLSurfaceView? = null
    private var program = 0
    private var texture = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private var textureHandle = 0
    @Volatile
    private var viewport = Size(1, 1)
    private var textureSize = Size(0, 0)

    @Volatile
    private var lastFrameSize: Size? = null

    // Reused across frames; grown only when a larger frame arrives.
    private var pixelBytes: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.LITTLE_ENDIAN)

    private val vertices: FloatBuffer = newFloatBuffer(8)
    private val texCoords: FloatBuffer = newFloatBuffer(8).apply {
        // Texture row 0 is uploaded first, so v=0 belongs to the top edge of the quad.
        put(
            floatArrayOf(
                0f, 0f,
                0f, 1f,
                1f, 0f,
                1f, 1f,
            )
        )
        flip()
    }

    /** Attaches the view that owns the GL context; calls to `render` are queued on it. */
    fun attach(surface: GLSurfaceView) {
        this.surface = surface
    }

    /** Last rectangle produced by [FrameGeometry.fit], in viewport pixels. */
    fun frameRect(): Rect = displayedRect

    override fun render(frame: PreviewFrame) {
        require(frame.pixels.size >= frame.size.width * frame.size.height) {
            "Frame pixel array is too small for ${frame.size.width}x${frame.size.height}"
        }
        // Publish geometry before the frame so tap mapping never sees a zero-area rect.
        displayedRect = FrameGeometry.fit(frame.size, viewport)
        pendingFrame = frame
        surface?.requestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            program = 0
            error("Could not link frame shader: $log")
        }
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)

        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        texCoordHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        textureHandle = GLES20.glGetUniformLocation(program, "uTexture")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        texture = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        textureSize = Size(0, 0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewport = Size(width.coerceAtLeast(1), height.coerceAtLeast(1))
        GLES20.glViewport(0, 0, viewport.width, viewport.height)
        lastFrameSize?.let(::updateVertices)
        // A frame may have arrived before the surface existed; force its first draw.
        surface?.requestRender()
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val frame = pendingFrame ?: return
        if (frame.size != lastFrameSize) {
            lastFrameSize = frame.size
            updateVertices(frame.size)
        }

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(textureHandle, 0)

        val pixels = copyPixels(frame)
        if (frame.size == textureSize) {
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, 0, 0,
                frame.size.width, frame.size.height,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels,
            )
        } else {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                frame.size.width, frame.size.height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels,
            )
            textureSize = frame.size
        }

        GLES20.glEnableVertexAttribArray(positionHandle)
        vertices.position(0)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, vertices)
        GLES20.glEnableVertexAttribArray(texCoordHandle)
        texCoords.position(0)
        GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(texCoordHandle)
    }

    /** Deletes GL objects on the thread that owns the context. */
    fun release() {
        surface?.queueEvent {
            pendingFrame = null
            if (texture != 0) {
                val textures = intArrayOf(texture)
                GLES20.glDeleteTextures(1, textures, 0)
                texture = 0
            }
            if (program != 0) {
                GLES20.glDeleteProgram(program)
                program = 0
            }
        }
        surface = null
    }

    private fun updateVertices(frameSize: Size) {
        val rect = FrameGeometry.fit(frameSize, viewport)
        displayedRect = rect
        val left = rect.left / viewport.width * 2f - 1f
        val right = rect.right / viewport.width * 2f - 1f
        val top = 1f - rect.top / viewport.height * 2f
        val bottom = 1f - rect.bottom / viewport.height * 2f
        vertices.clear()
        vertices.put(
            floatArrayOf(
                left, top,
                left, bottom,
                right, top,
                right, bottom,
            )
        )
        vertices.flip()
    }

    /**
     * Copies exactly the visible pixels into the reusable LITTLE_ENDIAN byte buffer, so the
     * texture upload has an explicit byte layout and ignores any padding in [PreviewFrame.pixels].
     */
    private fun copyPixels(frame: PreviewFrame): ByteBuffer {
        val count = frame.size.width * frame.size.height
        val byteCount = count * Int.SIZE_BYTES
        if (pixelBytes.capacity() < byteCount) {
            pixelBytes = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.LITTLE_ENDIAN)
        }
        pixelBytes.clear()
        pixelBytes.asIntBuffer().put(frame.pixels, 0, count)
        pixelBytes.position(0)
        pixelBytes.limit(byteCount)
        return pixelBytes
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("Could not compile frame shader: $log")
        }
        return shader
    }

    private fun newFloatBuffer(size: Int): FloatBuffer =
        ByteBuffer.allocateDirect(size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

    private companion object {
        private val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                vTexCoord = aTexCoord;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """.trimIndent()

        private val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            varying vec2 vTexCoord;
            void main() {
                // ARGB ints are written LITTLE_ENDIAN, so their bytes reach GL_RGBA as B,G,R,A.
                // Swizzle them back to R,G,B,A; GL_UNSIGNED_BYTE reads these bytes directly.
                gl_FragColor = texture2D(uTexture, vTexCoord).bgra;
            }
        """.trimIndent()
    }
}
