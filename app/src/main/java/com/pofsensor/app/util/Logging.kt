package com.pofsensor.app.util

import android.util.Log

/**
 * Thin typed wrapper around android.util.Log that prefixes every tag with
 * "POF/" to make scientific logs easy to grep from logcat during field trials.
 */
object POFLog {
    private const val PREFIX = "POF/"
    fun d(tag: String, msg: String) = Log.d("$PREFIX$tag", msg)
    fun i(tag: String, msg: String) = Log.i("$PREFIX$tag", msg)
    fun w(tag: String, msg: String, tr: Throwable? = null) =
        if (tr != null) Log.w("$PREFIX$tag", msg, tr) else Log.w("$PREFIX$tag", msg)
    fun e(tag: String, msg: String, tr: Throwable? = null) =
        if (tr != null) Log.e("$PREFIX$tag", msg, tr) else Log.e("$PREFIX$tag", msg)
}
