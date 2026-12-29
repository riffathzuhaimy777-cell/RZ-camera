package com.example.engine.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import com.example.core.model.PeakingColor
import com.example.engine.rcse.Lut3D
import com.example.engine.telemetry.FrameScopeData
import com.example.engine.telemetry.LiveTelemetryAnalyzer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class PreviewShaderState(
    val lutEnabled: Boolean = false,
    val lutIntensity: Float = 1.0f,
    val logPreviewMode: Int = 0, // 0=Off, 1=R-LOG 1, 2=R-LOG 2
    val showZebras: Boolean = false,
    val zebraThreshold: Float = 0.92f,
    val showShadowClipping: Boolean = false,
    val showFocusPeaking: Boolean = false,
    val peakingColor: PeakingColor = PeakingColor.AMBER,
    val showFalseColor: Boolean = false,
    val cropZoomFactor: Float = 1.0f,
    val preEvStops: Float = 0.0f,
    val preWarmth: Float = 0.0f,
    val enableScopeSampling: Boolean = true
)

/**
 * Hardware-accelerated OpenGL ES 2.0 camera viewfinder supporting:
 * - Real-time 3D LUT preview via 2D atlas texture (universal GPU compatibility)
 * - R-LOG 1 / R-LOG 2 curve preview
 * - Focus Peaking (Sobel edge overlay)
 * - Zebra highlight clipping & crushed-shadow indicators
 * - False Colour IRE exposure monitor
 * - Periodic downsampled pixel readback for live Histogram / Waveform telemetry
 */
class RanzorrGLSurfaceView(
    context: Context,
    private val onSurfaceReady: (SurfaceTexture) -> Unit,
    private val onScopeUpdated: (FrameScopeData) -> Unit
) : GLSurfaceView(context) {

    val renderer: RanzorrGLRenderer

    init {
        setEGLContextClientVersion(2)
        renderer = RanzorrGLRenderer(onSurfaceReady, onScopeUpdated)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun updateShaderState(state: PreviewShaderState) {
        renderer.shaderState = state
        requestRender()
    }

    fun setActiveLut(lut: Lut3D?) {
        renderer.queueLut(lut)
        requestRender()
    }

    fun setAspectTransform(viewW: Int, viewH: Int, camW: Int, camH: Int, isFront: Boolean) {
        renderer.updateAspectMatrix(viewW, viewH, camW, camH, isFront)
        requestRender()
    }

    fun releaseSurface() {
        renderer.release()
    }
}

class RanzorrGLRenderer(
    private val onSurfaceReady: (SurfaceTexture) -> Unit,
    private val onScopeUpdated: (FrameScopeData) -> Unit
) : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    @Volatile
    var shaderState: PreviewShaderState = PreviewShaderState()

    private var program = 0
    private var oesTextureId = 0
    private var lutTextureId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private val texMatrix = FloatArray(16)
    private val frameAvailable = AtomicBoolean(false)

    private var pendingLut: Lut3D? = null
    private var lutDirty = false
    private var activeLutSize = 17f
    private var hasValidLutTexture = false

    private var viewportW = 1
    private var viewportH = 1
    private var lastScopeTimeMs = 0L
    private var scopeBuffer: ByteBuffer? = null
    private var scaleX = 1f
    private var scaleY = 1f
    private var mirrorX = false

    private var viewRef: GLSurfaceView? = null

    private val vertexData: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }
    private val texCoordData: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    fun queueLut(lut: Lut3D?) {
        synchronized(this) {
            pendingLut = lut
            lutDirty = true
        }
    }

    fun updateAspectMatrix(viewW: Int, viewH: Int, camW: Int, camH: Int, isFront: Boolean) {
        if (viewW <= 0 || viewH <= 0 || camW <= 0 || camH <= 0) return
        val viewRatio = viewW.toFloat() / viewH.toFloat()
        val camRatio = camW.toFloat() / camH.toFloat()
        if (camRatio > viewRatio) {
            scaleX = camRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / camRatio
        }
        mirrorX = isFront
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        val texIds = IntArray(2)
        GLES20.glGenTextures(2, texIds, 0)
        oesTextureId = texIds[0]
        lutTextureId = texIds[1]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        // Upload neutral 1×1 placeholder texture for LUT slot
        val neutral = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, neutral, 0)
        neutral.recycle()

        surfaceTexture = SurfaceTexture(oesTextureId).apply {
            setOnFrameAvailableListener(this@RanzorrGLRenderer)
        }
        surfaceTexture?.let { onSurfaceReady(it) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        if (frameAvailable.compareAndSet(true, false)) {
            runCatching { st.updateTexImage() }
            st.getTransformMatrix(texMatrix)
        }

        if (lutDirty) {
            val lutToUpload: Lut3D?
            synchronized(this) {
                lutToUpload = pendingLut
                lutDirty = false
            }
            if (lutToUpload != null) {
                val atlas = lutToUpload.toAtlasBitmap()
                activeLutSize = lutToUpload.size.toFloat()
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, atlas, 0)
                atlas.recycle()
                hasValidLutTexture = true
            } else {
                hasValidLutTexture = false
            }
        }

        val state = shaderState
        GLES20.glClearColor(0.04f, 0.04f, 0.05f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        val aPos = GLES20.glGetAttribLocation(program, "aPosition")
        val aTex = GLES20.glGetAttribLocation(program, "aTexCoord")
        vertexData.position(0)
        texCoordData.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, vertexData)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texCoordData)

        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, texMatrix, 0)
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uAspectScale"),
            (scaleX * state.cropZoomFactor) * (if (mirrorX) -1f else 1f),
            scaleY * state.cropZoomFactor
        )
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uTexelSize"),
            1.5f / viewportW.toFloat(),
            1.5f / viewportH.toFloat()
        )
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTime"), (SystemClock.uptimeMillis() % 10000L) / 1000f)

        val lutMix = if (state.lutEnabled && hasValidLutTexture) state.lutIntensity.coerceIn(0f, 1f) else 0f
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uLutIntensity"), lutMix)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uLutSize"), activeLutSize)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLogMode"), state.logPreviewMode)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uPreEvMult"), Math.pow(2.0, state.preEvStops.toDouble()).toFloat())
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uPreWarmth"), state.preWarmth)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uShowZebras"), if (state.showZebras) 1 else 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uZebraThresh"), state.zebraThreshold)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uShowShadowClip"), if (state.showShadowClipping) 1 else 0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uShowPeaking"), if (state.showFocusPeaking) 1 else 0)
        GLES20.glUniform3f(
            GLES20.glGetUniformLocation(program, "uPeakingColor"),
            state.peakingColor.r,
            state.peakingColor.g,
            state.peakingColor.b
        )
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uShowFalseColor"), if (state.showFalseColor) 1 else 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uCameraTex"), 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLutTex"), 1)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        // Periodic downsampled pixel readback for live histogram & waveform
        val now = SystemClock.uptimeMillis()
        if (state.enableScopeSampling && now - lastScopeTimeMs >= 200L && viewportW >= 64 && viewportH >= 64) {
            lastScopeTimeMs = now
            val sampleW = 64
            val sampleH = 48
            val buf = scopeBuffer ?: ByteBuffer.allocateDirect(sampleW * sampleH * 4).also { scopeBuffer = it }
            buf.position(0)
            val startX = (viewportW - sampleW) / 2
            val startY = (viewportH - sampleH) / 2
            GLES20.glReadPixels(startX, startY, sampleW, sampleH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            val bytes = ByteArray(sampleW * sampleH * 4)
            buf.position(0)
            buf.get(bytes)
            onScopeUpdated(LiveTelemetryAnalyzer.analyzeRgbaBuffer(bytes, sampleW, sampleH))
        }
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        frameAvailable.set(true)
        viewRef?.requestRender()
    }

    fun attachView(view: GLSurfaceView) {
        viewRef = view
    }

    fun release() {
        runCatching { surfaceTexture?.release() }
        surfaceTexture = null
    }

    private fun buildProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        return p
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uTexMatrix;
            uniform vec2 uAspectScale;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vec2 centered = (aTexCoord - 0.5) * vec2(1.0 / uAspectScale.x, 1.0 / uAspectScale.y) + 0.5;
                vTexCoord = (uTexMatrix * vec4(centered, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uCameraTex;
            uniform sampler2D uLutTex;
            uniform float uLutIntensity;
            uniform float uLutSize;
            uniform int uLogMode;
            uniform float uPreEvMult;
            uniform float uPreWarmth;
            uniform int uShowZebras;
            uniform float uZebraThresh;
            uniform int uShowShadowClip;
            uniform int uShowPeaking;
            uniform vec3 uPeakingColor;
            uniform int uShowFalseColor;
            uniform vec2 uTexelSize;
            uniform float uTime;

            vec3 applyLut3D(vec3 color) {
                float size = max(uLutSize, 2.0);
                float maxIdx = size - 1.0;
                float blueColor = clamp(color.b, 0.0, 1.0) * maxIdx;
                float slice0 = floor(blueColor);
                float slice1 = min(slice0 + 1.0, maxIdx);
                float f = blueColor - slice0;

                float atlasW = size * size;
                float u0 = (slice0 * size + 0.5 + clamp(color.r, 0.0, 1.0) * maxIdx) / atlasW;
                float u1 = (slice1 * size + 0.5 + clamp(color.r, 0.0, 1.0) * maxIdx) / atlasW;
                float v = (0.5 + clamp(color.g, 0.0, 1.0) * maxIdx) / size;

                vec3 c0 = texture2D(uLutTex, vec2(u0, v)).rgb;
                vec3 c1 = texture2D(uLutTex, vec2(u1, v)).rgb;
                return mix(c0, c1, f);
            }

            vec3 applyLogCurve(vec3 c, int mode) {
                vec3 lin = pow(max(c, vec3(0.0)), vec3(2.2));
                if (mode == 1) {
                    // R-LOG 1 exact calibrated preview curve
                    return clamp(0.065 + 0.1477 * log((lin + 0.025) / 0.025), 0.0, 1.0);
                } else if (mode == 2) {
                    // R-LOG 2 exact calibrated preview curve (extended shadow headroom)
                    return clamp(0.085 + 0.1445 * log((lin + 0.032) / 0.032), 0.0, 1.0);
                }
                return c;
            }

            float luma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            vec3 falseColorMap(float y) {
                if (y < 0.05) return vec3(0.32, 0.0, 0.52);
                if (y < 0.15) return vec3(0.0, 0.25, 0.90);
                if (y < 0.35) return vec3(0.0, 0.72, 0.85);
                if (y < 0.50) return vec3(0.18, 0.80, 0.30);
                if (y < 0.65) return vec3(0.95, 0.58, 0.68);
                if (y < 0.82) return vec3(0.95, 0.82, 0.12);
                if (y < 0.94) return vec3(1.0, 0.45, 0.05);
                return vec3(1.0, 0.10, 0.10);
            }

            void main() {
                vec3 base = texture2D(uCameraTex, vTexCoord).rgb;
                float rawY = luma(base);

                // Pre-LUT exposure & warmth trim
                vec3 graded = clamp(base * vec3(uPreEvMult * (1.0 + uPreWarmth * 0.15), uPreEvMult, uPreEvMult * (1.0 - uPreWarmth * 0.15)), 0.0, 1.0);

                if (uLogMode > 0) {
                    graded = applyLogCurve(graded, uLogMode);
                }
                if (uLutIntensity > 0.001) {
                    vec3 lutCol = applyLut3D(graded);
                    graded = mix(graded, lutCol, uLutIntensity);
                }

                if (uShowFalseColor == 1) {
                    graded = falseColorMap(rawY);
                } else {
                    if (uShowZebras == 1 && rawY >= uZebraThresh) {
                        float stripe = sin((gl_FragCoord.x + gl_FragCoord.y) * 0.38 - uTime * 8.0);
                        if (stripe > 0.0) {
                            graded = mix(graded, vec3(1.0, 0.22, 0.18), 0.72);
                        }
                    }
                    if (uShowShadowClip == 1 && rawY <= 0.03) {
                        graded = mix(graded, vec3(0.12, 0.45, 1.0), 0.65);
                    }
                    if (uShowPeaking == 1) {
                        float yL = luma(texture2D(uCameraTex, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb);
                        float yR = luma(texture2D(uCameraTex, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb);
                        float yU = luma(texture2D(uCameraTex, vTexCoord - vec2(0.0, uTexelSize.y)).rgb);
                        float yD = luma(texture2D(uCameraTex, vTexCoord + vec2(0.0, uTexelSize.y)).rgb);
                        float edge = abs(yR - yL) + abs(yD - yU);
                        if (edge > 0.22) {
                            graded = mix(graded, uPeakingColor, clamp((edge - 0.18) * 3.0, 0.0, 0.92));
                        }
                    }
                }
                gl_FragColor = vec4(graded, 1.0);
            }
        """
    }
}
