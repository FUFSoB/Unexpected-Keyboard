package juloo.keyboard2;

import android.content.Context;
import android.os.Build.VERSION;
import android.os.Vibrator;
import android.os.VibrationEffect;
import android.view.HapticFeedbackConstants;
import android.view.View;

public final class VibratorCompat
{
  public static enum Mode
  {
    TAP,
    SLIDING,
    NONE,
    /** The modes below are used in the touch typing mode, to tell keys apart
        without looking. See [Config.touch_distinct_haptics]. */
    /** Space bar and enter. */
    TAP_HEAVY,
    /** Backspace. */
    TAP_LIGHT,
    /** The word was autocorrected: two pulses. */
    AUTOCORRECT,
  };

  public static void vibrate(View v, Config config, Mode mode)
  {
    switch (mode)
    {
      case TAP:
        if (config.vibrate_custom)
          vibrator_vibrate(v, config.vibrate_duration);
        else
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP,
              HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        break;
      case SLIDING:
        if (config.vibrate_custom)
          vibrator_vibrate(v, config.vibrate_duration / 2);
        else if (VERSION.SDK_INT >= 29)
          get_vibrator(v).vibrate(get_effect_tick());
        else
          vibrator_vibrate(v, 10);
        break;
      case NONE:
        break;
      case TAP_HEAVY:
        if (config.vibrate_custom)
          vibrator_vibrate(v, config.vibrate_duration * 2);
        else
          // The heavy click. [VIRTUAL_KEY] is the same click as
          // [KEYBOARD_TAP] in AOSP.
          v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS,
              HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        break;
      case TAP_LIGHT:
        if (config.vibrate_custom)
          vibrator_vibrate(v, config.vibrate_duration / 2);
        else
          v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK,
              HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        break;
      case AUTOCORRECT:
        // The double click. [CONFIRM] is a single click like [KEYBOARD_TAP]
        // in AOSP.
        if (!config.vibrate_custom && VERSION.SDK_INT >= 30)
          v.performHapticFeedback(HapticFeedbackConstants.REJECT,
              HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        // The vibrations are turned off with a duration of [0].
        else if (!config.vibrate_custom || config.vibrate_duration > 0)
        {
          long d = config.vibrate_custom ? config.vibrate_duration : 15;
          vibrator_pattern(v, new long[]{ 0, d, 60, d });
        }
        break;
    }
  }

  @SuppressWarnings("deprecation")
  static void vibrator_pattern(View v, long[] pattern)
  {
    try
    {
      if (VERSION.SDK_INT >= 26)
        get_vibrator(v).vibrate(VibrationEffect.createWaveform(pattern, -1));
      else
        get_vibrator(v).vibrate(pattern, -1);
    }
    catch (Exception e) {}
  }

  /** Use the older [Vibrator] when the newer API is not available or the user
      wants more control. */
  static void vibrator_vibrate(View v, long duration)
  {
    if (duration <= 0)
      return;
    try
    {
      get_vibrator(v).vibrate(duration);
    }
    catch (Exception e) {}
  }

  static VibrationEffect _effect_tick = null;

  static VibrationEffect get_effect_tick()
  {
    if (_effect_tick == null)
      _effect_tick = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK);
    return _effect_tick;
  }

  static Vibrator vibrator_service = null;

  static Vibrator get_vibrator(View v)
  {
    if (vibrator_service == null)
    {
      vibrator_service =
        (Vibrator)v.getContext().getSystemService(Context.VIBRATOR_SERVICE);
    }
    return vibrator_service;
  }
}
