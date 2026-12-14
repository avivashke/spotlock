package com.spotlock.app.remote

import android.content.Context
import java.security.SecureRandom

/**
 * Settings and address for the remote control link. The code is the only key,
 * so it is kept on the phone and shown in the Setup tab.
 */
object Remote {

    const val BASE = "https://spotlock-relay.avivashke95.workers.dev"

    private const val PREFS = "spotlock"
    private const val KEY_CODE = "remote_code"
    private const val KEY_ON = "remote_on"

    // No I, O, 0 or 1: they look alike when read from a phone screen.
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun code(context: Context): String? = prefs(context).getString(KEY_CODE, null)

    fun newCode(context: Context): String {
        val random = SecureRandom()
        val sb = StringBuilder()
        repeat(8) { sb.append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        val value = sb.toString()
        prefs(context).edit().putString(KEY_CODE, value).apply()
        return value
    }

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ON, false) && code(context) != null

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        if (on) {
            RemoteControlService.start(context)
        } else {
            RemoteControlService.stop(context)
        }
    }

    /** Start the link again after a restart, if the user had it on. */
    fun maybeStart(context: Context) {
        if (isEnabled(context)) RemoteControlService.start(context)
    }
}
