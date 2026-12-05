package juloo.keyboard2.suggestions;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build.VERSION;
import android.os.PersistableBundle;

/** The text that was recently copied, suggested for pasting while no word is
    being typed. It's not suggested anymore once pasted or when a word is
    typed. */
public final class ClipboardSuggestion
{
  /** Clips older than that are not suggested. */
  static final long MAX_AGE_MS = 5 * 60 * 1000;
  static final int MAX_LABEL_LENGTH = 24;
  /** The clipboard icon of the key font, followed by a space. The label must
      be drawn with [is_label] in mind. */
  static final String LABEL_PREFIX = "\uE017 ";

  ClipboardManager _cm;
  /** Identifies the current clip: its timestamp or when it was noticed. */
  long _clip_time = -1;
  /** Value of [_clip_time] of the clip that shouldn't be suggested anymore. */
  long _dismissed_time = -1;
  String _text = null;
  String _label = null;

  public ClipboardSuggestion(Context ctx)
  {
    _cm = (ClipboardManager)ctx.getSystemService(Context.CLIPBOARD_SERVICE);
    // The time a clip was set is not known before API 26.
    if (_cm != null && VERSION.SDK_INT < 26)
      _cm.addPrimaryClipChangedListener(() -> {
        _clip_time = System.currentTimeMillis();
        _text = null;
      });
  }

  /** Whether [s] is the label of a clipboard suggestion. Its first character
      must be drawn with the key font. */
  public static boolean is_label(String s)
  {
    return s != null && s.startsWith(LABEL_PREFIX);
  }

  /** The label of the suggestion or [null] if there's nothing to suggest. */
  public String label()
  {
    if (!refresh() || _clip_time == _dismissed_time
        || System.currentTimeMillis() - _clip_time > MAX_AGE_MS)
      return null;
    return _label;
  }

  /** The text to paste if [label] is the label of the suggestion. */
  public String text_for(String label)
  {
    return (_label != null && _label.equals(label)) ? _text : null;
  }

  /** Stop suggesting the current clip. */
  public void dismiss()
  {
    _dismissed_time = _clip_time;
  }

  /** Read the clipboard if it changed. Returns [false] if there's no text. */
  boolean refresh()
  {
    if (_cm == null)
      return false;
    try
    {
      ClipDescription desc = _cm.getPrimaryClipDescription();
      if (desc == null || is_sensitive(desc))
        return false;
      if (VERSION.SDK_INT >= 26)
      {
        long t = desc.getTimestamp();
        if (t != _clip_time)
        {
          _clip_time = t;
          _text = null;
        }
      }
      else if (_clip_time < 0)
        return false;
      if (_text == null)
        read_clip();
      return _text != null;
    }
    catch (Exception _e)
    {
      // The clipboard can't be read when the keyboard doesn't have the focus.
      return false;
    }
  }

  void read_clip()
  {
    ClipData clip = _cm.getPrimaryClip();
    if (clip == null || clip.getItemCount() == 0)
      return;
    CharSequence t = clip.getItemAt(0).getText();
    if (t == null || t.toString().trim().isEmpty())
      return;
    _text = t.toString();
    _label = make_label(_text);
  }

  static boolean is_sensitive(ClipDescription desc)
  {
    if (VERSION.SDK_INT < 24)
      return false;
    PersistableBundle extras = desc.getExtras();
    return extras != null
      && extras.getBoolean("android.content.extra.IS_SENSITIVE", false);
  }

  /** The beginning of the text on one line. */
  static String make_label(String text)
  {
    String s = text.trim().replaceAll("\\s+", " ");
    if (s.length() > MAX_LABEL_LENGTH)
    {
      int end = MAX_LABEL_LENGTH;
      if (Character.isHighSurrogate(s.charAt(end - 1)))
        end--;
      s = s.substring(0, end) + "…";
    }
    return LABEL_PREFIX + s;
  }
}
