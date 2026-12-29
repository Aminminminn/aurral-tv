package com.aurral.tv.walk

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.aurral.tv.MainActivity
import com.aurral.tv.ui.components.FocusLog
import java.util.Random

/**
 * Works the app with the remote's keys from inside it, for measuring on a real
 * TV. Keys sent this way reach only the app's own windows, and starting a
 * process for each, as `adb shell input` does, would slow down what is measured.
 *
 *     adb shell am instrument -w -e keys "D4@500 R8@300" <package>/com.aurral.tv.walk.Walk
 *     adb shell am instrument -w -e random 400 -e seed 7 <package>/com.aurral.tv.walk.Walk
 * `before` leads to where either starts.
 *
 *     adb shell am instrument -w -e clip '北の星' -e keys "U1 R1 =bar:Search O1 =search:field V1" <package>/com.aurral.tv.walk.Walk
 *
 * Only in builds made with -Pwalk. Needs `setprop log.tag.AurralFocus DEBUG`.
 */
class Walk : Instrumentation() {
    private lateinit var args: Bundle
    private lateinit var activity: Activity

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = startActivitySync(intent)
        pause(args.getString("wait")?.toLong() ?: 6_000)
        val result = Bundle()
        val said = runCatching {
            // Text that adb can't type, such as Japanese, to paste into a field.
            args.getString("clip")?.let { text ->
                val clipboard = targetContext.getSystemService(ClipboardManager::class.java)
                runOnMainSync { clipboard.setPrimaryClip(ClipData.newPlainText("walk", text)) }
            }
            args.getString("before")?.let { keys(it) }
            args.getString("random")?.let { return@runCatching random(it.toInt(), args.getString("seed")?.toLong() ?: 1) }
            // What came before doesn't count.
            targetContext.getExternalFilesDir(null)?.let { folder ->
                if (args.getString("trace") != null) Debug.startMethodTracingSampling("$folder/walk.trace", 32 shl 20, 500)
            }
            say("measuring from here")
            pause(2_000)
            keys(args.getString("keys").orEmpty())
            if (args.getString("trace") != null) Debug.stopMethodTracing()
            "focus on ${FocusLog.now}"
        }.getOrElse { "FAILED: $it" }
        say(said)
        // Leaves time to read the frame statistics, which go with the process.
        pause(args.getString("stay")?.toLong() ?: 0)
        result.putString(REPORT_KEY_STREAMRESULT, said + "\n")
        finish(Activity.RESULT_OK, result)
    }

    /** `R8@300`: Right eight times, 300 ms apart. Letters: U D L R, O for OK, B for Back, M for Menu, P for Play/Pause, V to paste. `=text` waits for focus on it, and `"daft_punk` types that on Search's keys. */
    private fun keys(script: String) {
        for (step in script.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            if (step.startsWith("=")) {
                val end = SystemClock.uptimeMillis() + 5_000
                while (FocusLog.now?.contains(step.drop(1)) != true) {
                    check(SystemClock.uptimeMillis() < end) { "focus on ${FocusLog.now}, not $step" }
                    pause(50)
                }
                continue
            }
            if (step.startsWith("\"")) {
                for (char in step.drop(1).replace('_', ' ')) {
                    sendStringSync(char.toString())
                    pause(150)
                }
                continue
            }
            val code = CODES.getValue(step[0])
            val times = step.drop(1).substringBefore('@').ifEmpty { "1" }.toInt()
            val gap = step.substringAfter('@', "300").toLong()
            repeat(times) {
                press(code)
                pause(gap)
            }
        }
    }

    /** Anywhere the keys lead, except out of the app and to what can't be taken back. */
    private fun random(count: Int, seed: Long): String {
        val dice = Random(seed)
        val seen = LinkedHashSet<String>()
        var lost = 0
        var sent = 0
        while (sent < count) {
            val on = FocusLog.now
            var code = when (dice.nextInt(100)) {
                in 0..24 -> KeyEvent.KEYCODE_DPAD_DOWN
                in 25..44 -> KeyEvent.KEYCODE_DPAD_RIGHT
                in 45..56 -> KeyEvent.KEYCODE_DPAD_UP
                in 57..66 -> KeyEvent.KEYCODE_DPAD_LEFT
                in 67..86 -> KeyEvent.KEYCODE_DPAD_CENTER
                in 87..95 -> KeyEvent.KEYCODE_BACK
                in 96..97 -> KeyEvent.KEYCODE_MENU
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER && (on == null || NOT_PRESSED.containsMatchIn(on))) code = KeyEvent.KEYCODE_DPAD_DOWN
            // Back on Home's bar leaves the app, as it should.
            if (code == KeyEvent.KEYCODE_BACK && on?.startsWith("bar:") == true) code = KeyEvent.KEYCODE_DPAD_RIGHT
            press(code)
            sent += 1
            pause(350L + dice.nextInt(400))
            var waited = 0
            // Loading pages may have nothing to focus for a moment.
            while (FocusLog.now == null && waited < 4_000) { pause(100); waited += 100 }
            val now = FocusLog.now
            if (now == null) {
                lost += 1
                say("LOST after key $sent, ${KeyEvent.keyCodeToString(code)} on $on")
            } else {
                seen += now.substringBefore(':')
            }
            say("$sent ${KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")} $on -> $now${if (waited > 0) " after $waited ms" else ""}")
        }
        return "$sent keys, focus lost $lost times, kinds of places: ${seen.joinToString()}"
    }

    private fun press(code: Int) {
        // The keyboard is a window of its own, and has the keys while it shows.
        val end = SystemClock.uptimeMillis() + 5_000
        while (activity.isFinishing || !inFront()) {
            check(SystemClock.uptimeMillis() < end) { "the app isn't in front" }
            pause(50)
        }
        if (code != KeyEvent.KEYCODE_V) return sendKeyDownUpSync(code)
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) sendKeySync(KeyEvent(now, now, action, code, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
    }

    private fun inFront(): Boolean {
        val info = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(info)
        return info.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun pause(ms: Long) = SystemClock.sleep(ms)

    private fun say(text: String) = Log.d("AurralWalk", text)

    private companion object {
        val CODES = mapOf(
            'U' to KeyEvent.KEYCODE_DPAD_UP, 'D' to KeyEvent.KEYCODE_DPAD_DOWN, 'L' to KeyEvent.KEYCODE_DPAD_LEFT,
            'R' to KeyEvent.KEYCODE_DPAD_RIGHT, 'O' to KeyEvent.KEYCODE_DPAD_CENTER, 'B' to KeyEvent.KEYCODE_BACK,
            'M' to KeyEvent.KEYCODE_MENU, 'P' to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 'V' to KeyEvent.KEYCODE_V,
        )

        /**
         * Leaves the app for the TV's settings or a permission, signs out, changes the
         * account or its server, or opens the keyboard, which has the keys to itself. Nor
         * may it ask the server for music it doesn't have: that is really downloaded.
         */
        val NOT_PRESSED = Regex("(?i)browse:save|add to playlist|add to library|release|request|download|activity:|playlist:run|retry|try again|quick scan|full scan|TV's settings|\\bmic\\b|another user|header|sign.?out|remove|delete|cancel|account|proxy|server|scan|switch|bar:user|field|key:tv|password|look:code|clear|new playlist|pl:new|rename|\\bpw")
    }
}
