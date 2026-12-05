package com.example.ui.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/**
 * Gboard-inspired strong, firm, crisp haptic feedback controller.
 * Uses short high-amplitude transient impulses (or hardware PRIMITIVE_CLICK / PRIMITIVE_THUD)
 * scaled cleanly by the user's adjustable [strength] setting (0 = Off .. 100 = Max).
 */
@Immutable
class AppHaptics(
  private val vibrator: Vibrator?,
  val strength: Int,
) {
  private val hasHardware: Boolean = vibrator?.hasVibrator() == true
  private val hasAmplitudeControl: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && (vibrator?.hasAmplitudeControl() == true)

  private val supportsClickPrimitive: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
      (vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) == true)

  private val supportsTickPrimitive: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
      (vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) == true)

  private val supportsThudPrimitive: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
      (vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD) == true)

  private val supportsLowTickPrimitive: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
      (vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK) == true)

  /** Firm, snappy Gboard-style tap for primary UI interactions (buttons, tabs, chips, cards, switches). */
  fun click(overrideStrength: Int = strength) {
    val level = overrideStrength.coerceIn(0, 100)
    if (level == 0 || !hasHardware) return
    val ratio = level / 100f

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClickPrimitive) {
      val scale = (0.35f + ratio * 0.65f).coerceIn(0.35f, 1.0f)
      val effect = VibrationEffect.startComposition()
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
        .compose()
      emit(effect)
      return
    }

    // Crisp, short, firm one-shot transient (never buzzy)
    val durationMs = (9f + ratio * 11f).roundToInt().toLong() // 10ms .. 20ms
    val amplitude = (75f + ratio * 180f).roundToInt().coerceIn(1, 255)
    emitOneShot(durationMs, amplitude)
  }

  /** Lighter, ultra-crisp micro-detent for slider ticks and rapid secondary toggles. */
  fun tick(overrideStrength: Int = strength) {
    val level = overrideStrength.coerceIn(0, 100)
    if (level == 0 || !hasHardware) return
    val ratio = level / 100f

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsTickPrimitive) {
      val scale = (0.28f + ratio * 0.58f).coerceIn(0.28f, 0.90f)
      val effect = VibrationEffect.startComposition()
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale)
        .compose()
      emit(effect)
      return
    }

    val durationMs = (6f + ratio * 6f).roundToInt().toLong() // 7ms .. 12ms
    val amplitude = (55f + ratio * 145f).roundToInt().coerceIn(1, 255)
    emitOneShot(durationMs, amplitude)
  }

  /** Strong, decisive mechanical thud for long-press actions, entering selection, and batch confirms. */
  fun heavy(overrideStrength: Int = strength) {
    val level = overrideStrength.coerceIn(0, 100)
    if (level == 0 || !hasHardware) return
    val ratio = level / 100f

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsThudPrimitive) {
      val scale = (0.48f + ratio * 0.52f).coerceIn(0.48f, 1.0f)
      val effect = VibrationEffect.startComposition()
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, scale)
        .compose()
      emit(effect)
      return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClickPrimitive) {
      val scale = (0.55f + ratio * 0.45f).coerceIn(0.55f, 1.0f)
      val effect = VibrationEffect.startComposition()
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
        .compose()
      emit(effect)
      return
    }

    val durationMs = (16f + ratio * 16f).roundToInt().toLong() // 17ms .. 32ms
    val amplitude = (120f + ratio * 135f).roundToInt().coerceIn(1, 255)
    emitOneShot(durationMs, amplitude)
  }

  /** Crisp two-beat confirmation pulse for downloads queued, batch operations, or copy/save feedback. */
  fun confirm(overrideStrength: Int = strength) {
    val level = overrideStrength.coerceIn(0, 100)
    if (level == 0 || !hasHardware) return
    val ratio = level / 100f

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClickPrimitive) {
      val firstScale = (0.35f + ratio * 0.45f).coerceIn(0.35f, 0.85f)
      val secondScale = (0.50f + ratio * 0.50f).coerceIn(0.50f, 1.0f)
      val firstPrim = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsLowTickPrimitive) {
        VibrationEffect.Composition.PRIMITIVE_LOW_TICK
      } else {
        VibrationEffect.Composition.PRIMITIVE_CLICK
      }
      val effect = VibrationEffect.startComposition()
        .addPrimitive(firstPrim, firstScale)
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, secondScale, 36)
        .compose()
      emit(effect)
      return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val dur1 = (8f + ratio * 7f).roundToInt().toLong()
      val dur2 = (12f + ratio * 10f).roundToInt().toLong()
      val amp1 = (80f + ratio * 130f).roundToInt().coerceIn(1, 255)
      val amp2 = (115f + ratio * 140f).roundToInt().coerceIn(1, 255)
      val effect = if (hasAmplitudeControl) {
        VibrationEffect.createWaveform(
          longArrayOf(0L, dur1, 34L, dur2),
          intArrayOf(0, amp1, 0, amp2),
          -1,
        )
      } else {
        VibrationEffect.createWaveform(longArrayOf(0L, dur1, 34L, dur2), -1)
      }
      emit(effect)
    } else {
      @Suppress("DEPRECATION")
      runCatching { vibrator?.vibrate(longArrayOf(0L, 12L, 34L, 18L), -1) }
    }
  }

  private fun emitOneShot(durationMs: Long, amplitude: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val amp = if (hasAmplitudeControl) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
      emit(VibrationEffect.createOneShot(durationMs.coerceAtLeast(1L), amp))
    } else {
      @Suppress("DEPRECATION")
      runCatching { vibrator?.vibrate(durationMs.coerceAtLeast(1L)) }
    }
  }

  private fun emit(effect: VibrationEffect) {
    val vib = vibrator ?: return
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
        vib.vibrate(effect, attrs)
      } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vib.vibrate(effect)
      }
    }
  }

  companion object {
    val NoOp = AppHaptics(vibrator = null, strength = 0)
  }
}

val LocalAppHaptics = staticCompositionLocalOf { AppHaptics.NoOp }

@Composable
fun rememberAppHaptics(strength: Int): AppHaptics {
  val context = LocalContext.current
  val vibrator = remember(context) { resolveVibrator(context) }
  return remember(vibrator, strength) { AppHaptics(vibrator = vibrator, strength = strength) }
}

private fun resolveVibrator(context: Context): Vibrator? =
  runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
      manager?.defaultVibrator
    } else {
      @Suppress("DEPRECATION")
      context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
  }.getOrNull()
