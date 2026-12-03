package com.example.sightbuddy.core

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import com.example.sightbuddy.core.llm.GpuClass
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone's GPU as its GL driver names it ("Mali-G52 MC2"), for the model
 * tiers (issue #33) and the feedback email. Read once per system build with a
 * tiny offscreen context, off the main thread, and remembered; until then
 * [renderer] is null and [weak] false, which changes nothing.
 */
class GpuInfo(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    var renderer: String? = prefs.getString(KEY_RENDERER, null)
        ?.takeIf { prefs.getString(KEY_BUILD, null) == Build.FINGERPRINT }
        private set

    /** A GPU Gemma is not recommended on. */
    val weak: Boolean get() = GpuClass.isWeak(renderer)

    private val _checked = MutableStateFlow(renderer != null)

    /**
     * True once the GPU has been asked (or was remembered), named or not. The
     * model setup offer waits for it, so a first launch on a weak GPU is never
     * offered Gemma before the answer is in.
     */
    val checked = _checked.asStateFlow()

    /** Reads the renderer if it is not known yet. Blocking: call it off the main thread. */
    fun read(): String? {
        renderer?.let { return it }
        val read = queryRenderer()
        if (read != null) {
            prefs.edit {
                putString(KEY_RENDERER, read)
                putString(KEY_BUILD, Build.FINGERPRINT)
            }
            renderer = read
            Log.i(TAG, "GPU: $read")
        }
        _checked.value = true
        return read
    }

    /**
     * An offscreen 1x1 GL ES 2 context, made current on this thread only long
     * enough to ask its name. The display is left initialised: terminating the
     * default display could disturb the app's own rendering.
     */
    private fun queryRenderer(): String? = try {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) {
            null
        } else {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val wanted = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE,
            )
            val config = configs.takeIf {
                EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0
            }?.get(0)
            if (config == null) {
                null
            } else {
                val context = EGL14.eglCreateContext(
                    display, config, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
                )
                val surface = EGL14.eglCreatePbufferSurface(
                    display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
                )
                try {
                    if (context != EGL14.EGL_NO_CONTEXT && surface != EGL14.EGL_NO_SURFACE &&
                        EGL14.eglMakeCurrent(display, surface, surface, context)
                    ) {
                        GLES20.glGetString(GLES20.GL_RENDERER)?.trim()?.ifEmpty { null }
                    } else {
                        null
                    }
                } finally {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                }
            }
        }
    } catch (e: Throwable) {
        Log.w(TAG, "Could not read the GPU's name", e)
        null
    }

    private companion object {
        const val TAG = "GpuInfo"
        const val PREFS = "sight_buddy_gpu"
        const val KEY_RENDERER = "renderer"
        const val KEY_BUILD = "build_fingerprint"
    }
}
