package com.example.renderer

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import com.example.domain.models.CalibrationSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Hardware-accelerated OpenGL ES 2.0 renderer consuming Media3 decoder frames via SurfaceTexture
 * (GL_TEXTURE_EXTERNAL_OES) and cropping the exact vertical slice [startV..endV] on GPU.
 * Also supports a live procedural calibration test pattern when no video frame is active.
 */
class OpenGLRenderer(
    private val onSurfaceReady: (Surface) -> Unit,
    private val onSurfaceReleased: () -> Unit = {}
) : GLSurfaceView.Renderer {

    @Volatile
    var screenIndex: Int = 0
        set(value) {
            field = value.coerceAtLeast(0)
            texCoordsDirty.set(true)
        }

    @Volatile
    var screenCount: Int = 2
        set(value) {
            field = value.coerceIn(2, 4)
            texCoordsDirty.set(true)
        }

    @Volatile
    var videoAspectRatio: Float = 16f / 9f
        set(value) {
            field = value.coerceIn(0.2f, 5.0f)
            texCoordsDirty.set(true)
        }

    @Volatile
    var videoRotationDegrees: Int = 0
        set(value) {
            field = value
            texCoordsDirty.set(true)
        }

    @Volatile
    var calibrationSettings: CalibrationSettings = CalibrationSettings()
        set(value) {
            field = value
            texCoordsDirty.set(true)
        }

    @Volatile
    var testPatternMode: Boolean = false

    @Volatile
    var flashHighlight: Boolean = false

    private var surfaceWidth: Int = 1080
    private var surfaceHeight: Int = 1920

    private var programHandle = 0
    private var oesTextureId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private val frameAvailable = AtomicBoolean(false)
    private val texCoordsDirty = AtomicBoolean(true)

    private var aPositionLoc = 0
    private var aTexCoordLoc = 0
    private var uStMatrixLoc = 0
    private var uTextureLoc = 0
    private var uBlackBarOpacityLoc = 0
    private var uTestPatternLoc = 0
    private var uSliceIndexLoc = 0
    private var uSliceCountLoc = 0
    private var uFlashLoc = 0

    private val stMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val vertexCoords = floatArrayOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f
    )
    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexCoords.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(vertexCoords)
        .apply { position(0) }

    private val texBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.024f, 0.027f, 0.043f, 1f) // #06070B obsidian void
        programHandle = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPositionLoc = GLES20.glGetAttribLocation(programHandle, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(programHandle, "aTexCoord")
        uStMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uStMatrix")
        uTextureLoc = GLES20.glGetUniformLocation(programHandle, "uTexture")
        uBlackBarOpacityLoc = GLES20.glGetUniformLocation(programHandle, "uBlackBarOpacity")
        uTestPatternLoc = GLES20.glGetUniformLocation(programHandle, "uTestPattern")
        uSliceIndexLoc = GLES20.glGetUniformLocation(programHandle, "uSliceIndex")
        uSliceCountLoc = GLES20.glGetUniformLocation(programHandle, "uSliceCount")
        uFlashLoc = GLES20.glGetUniformLocation(programHandle, "uFlash")

        oesTextureId = createExternalTexture()
        val st = SurfaceTexture(oesTextureId).apply {
            setOnFrameAvailableListener { frameAvailable.set(true) }
        }
        surfaceTexture = st
        val surf = Surface(st)
        videoSurface = surf
        texCoordsDirty.set(true)
        onSurfaceReady(surf)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        texCoordsDirty.set(true)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val st = surfaceTexture
        if (st != null && frameAvailable.compareAndSet(true, false)) {
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(stMatrix)
            }
        }

        if (texCoordsDirty.compareAndSet(true, false)) {
            updateTexBuffer()
        }

        GLES20.glUseProgram(programHandle)

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

        texBuffer.position(0)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texBuffer)

        GLES20.glUniformMatrix4fv(uStMatrixLoc, 1, false, stMatrix, 0)
        GLES20.glUniform1f(uBlackBarOpacityLoc, calibrationSettings.blackBarOpacity)
        GLES20.glUniform1i(uTestPatternLoc, if (testPatternMode) 1 else 0)
        GLES20.glUniform1f(uSliceIndexLoc, screenIndex.toFloat())
        GLES20.glUniform1f(uSliceCountLoc, screenCount.toFloat())
        GLES20.glUniform1f(uFlashLoc, if (flashHighlight) 1f else 0f)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glUniform1i(uTextureLoc, 0)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTexCoordLoc)
    }

    private fun updateTexBuffer() {
        val displayAr = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        val region = VerticalCropCalculator.calculateRegion(
            screenIndex = screenIndex,
            screenCount = screenCount,
            videoAspectRatio = videoAspectRatio,
            singleDisplayAspectRatio = displayAr,
            calibration = calibrationSettings
        )
        val coords = TextureCoordinateMapper.buildQuadTexCoords(region, videoRotationDegrees)
        texBuffer.clear()
        texBuffer.put(coords)
        texBuffer.position(0)
    }

    fun release() {
        onSurfaceReleased()
        runCatching { videoSurface?.release() }
        videoSurface = null
        runCatching { surfaceTexture?.release() }
        surfaceTexture = null
        if (oesTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
            oesTextureId = 0
        }
        if (programHandle != 0) {
            GLES20.glDeleteProgram(programHandle)
            programHandle = 0
        }
    }

    private fun createExternalTexture(): Int {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val id = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return id
    }

    private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        return GLES20.glCreateProgram().also { program ->
            GLES20.glAttachShader(program, vShader)
            GLES20.glAttachShader(program, fShader)
            GLES20.glLinkProgram(program)
            GLES20.glDeleteShader(vShader)
            GLES20.glDeleteShader(fShader)
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        return GLES20.glCreateShader(type).also { shader ->
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uStMatrix;
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vRawTexCoord;
            varying vec2 vTransformedCoord;
            void main() {
                gl_Position = aPosition;
                vRawTexCoord = aTexCoord;
                vec4 transformed = uStMatrix * vec4(aTexCoord, 0.0, 1.0);
                vTransformedCoord = transformed.xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform float uBlackBarOpacity;
            uniform int uTestPattern;
            uniform float uSliceIndex;
            uniform float uSliceCount;
            uniform float uFlash;
            varying vec2 vRawTexCoord;
            varying vec2 vTransformedCoord;
            void main() {
                if (uTestPattern == 1) {
                    vec2 uv = clamp(vRawTexCoord, 0.0, 1.0);
                    float gridX = step(0.96, fract(uv.x * 10.0));
                    float gridY = step(0.96, fract(uv.y * 10.0));
                    float diag = smoothstep(0.015, 0.0, abs(uv.x - (1.0 - uv.y)));
                    vec3 base = mix(vec3(0.04, 0.06, 0.10), vec3(0.10, 0.25, 0.34), uv.y);
                    vec3 amber = vec3(0.96, 0.65, 0.14);
                    vec3 cyan = vec3(0.13, 0.83, 0.93);
                    vec3 col = base + cyan * (gridX + gridY) * 0.28 + amber * diag * 0.9;
                    float edge = step(0.985, vRawTexCoord.y) + step(vRawTexCoord.y, 0.015);
                    col = mix(col, amber, clamp(edge, 0.0, 1.0));
                    col = mix(col, vec3(1.0, 0.9, 0.6), uFlash * 0.45);
                    gl_FragColor = vec4(col, 1.0);
                    return;
                }

                // Letterbox/pillarbox bounds outside [0, 1] render clean black cinema bars
                if (vRawTexCoord.x < 0.0 || vRawTexCoord.x > 1.0 || vRawTexCoord.y < 0.0 || vRawTexCoord.y > 1.0) {
                    vec3 bar = vec3(0.024, 0.027, 0.043) * (1.0 - uBlackBarOpacity);
                    gl_FragColor = vec4(bar, 1.0);
                    return;
                }

                vec4 color = texture2D(uTexture, vTransformedCoord);
                color.rgb = mix(color.rgb, vec3(1.0, 0.82, 0.4), uFlash * 0.35);
                gl_FragColor = color;
            }
        """
    }
}
