package juloo.keyboard2.suggestions;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build.VERSION;
import android.net.Uri;
import juloo.keyboard2.ClipboardHistoryService;
import juloo.keyboard2.R;

/** The text or image that was recently copied, suggested for pasting while no
    word is being typed. A screenshot taken after it is suggested instead, see
    [ScreenshotWatcher]. They are not suggested anymore once pasted or when a
    word is typed. */
public final class ClipboardSuggestion
{
  /** Clips and screenshots older than that are not suggested. */
  public static final long MAX_AGE_MS = 5 * 60 * 1000;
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
  /** Whether the clip is an image, [_text] is then [null]. */
  boolean _is_image = false;
  final String _image_label;
  /** Whether the suggestion shown is the screenshot rather than the clip. */
  boolean _showing_screenshot = false;
  /** Time of the screenshot that shouldn't be suggested anymore. */
  long _dismissed_screenshot = -1;
  final String _screenshot_label;

  public ClipboardSuggestion(Context ctx)
  {
    _image_label = LABEL_PREFIX + ctx.getString(R.string.clipboard_image);
    _screenshot_label = LABEL_PREFIX
      + ctx.getString(R.string.clipboard_screenshot);
    _cm = (ClipboardManager)ctx.getSystemService(Context.CLIPBOARD_SERVICE);
    // The time a clip was set is not known before API 26.
    if (_cm != null && VERSION.SDK_INT < 26)
      _cm.addPrimaryClipChangedListener(() -> {
        _clip_time = System.currentTimeMillis();
        _text = null;
        _is_image = false;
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
    boolean clip = refresh() && _clip_time != _dismissed_time
      && !too_old(_clip_time);
    ClipboardHistoryService.Clip shot = screenshot();
    _showing_screenshot = shot != null && shot.time != _dismissed_screenshot
      && !too_old(shot.time) && (!clip || shot.time > _clip_time);
    if (_showing_screenshot)
      return _screenshot_label;
    return clip ? _label : null;
  }

  static boolean too_old(long time)
  {
    return System.currentTimeMillis() - time > MAX_AGE_MS;
  }

  /** The text to paste if [label] is the label of the suggestion. */
  public String text_for(String label)
  {
    if (_showing_screenshot)
      return null;
    return (_label != null && _label.equals(label)) ? _text : null;
  }

  /** The image to paste if [label] is the label of the suggestion. */
  public ClipboardHistoryService.Clip image_for(String label)
  {
    if (_showing_screenshot)
      return _screenshot_label.equals(label) ? screenshot() : null;
    if (!_is_image || _label == null || !_label.equals(label))
      return null;
    return current_image();
  }

  /** The screenshot just taken, once it is copied. */
  static ClipboardHistoryService.Clip screenshot()
  {
    ClipboardHistoryService s = ClipboardHistoryService.instance();
    return (s == null) ? null : s.screenshot();
  }

  /** The image in the clipboard, once it is copied by the clipboard
      history. */
  static ClipboardHistoryService.Clip current_image()
  {
    ClipboardHistoryService s = ClipboardHistoryService.instance();
    return (s == null) ? null : s.current_image();
  }

  /** The image shown in the suggestion of [label], or [null]. */
  public static ClipboardHistoryService.Clip image_of_label(Context ctx,
      String label)
  {
    if (!is_label(label))
      return null;
    if (label.equals(LABEL_PREFIX
          + ctx.getString(R.string.clipboard_screenshot)))
      return screenshot();
    if (label.equals(LABEL_PREFIX + ctx.getString(R.string.clipboard_image)))
      return current_image();
    return null;
  }

  /** Stop suggesting the current clip and the screenshot. */
  public void dismiss()
  {
    _dismissed_time = _clip_time;
    ClipboardHistoryService.Clip shot = screenshot();
    if (shot != null)
      _dismissed_screenshot = shot.time;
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
          _is_image = false;
        }
      }
      else if (_clip_time < 0)
        return false;
      if (_text == null && !_is_image)
        read_clip();
      // An image is suggested once it has been copied.
      return _text != null || (_is_image && current_image() != null);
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
    Uri uri = clip.getItemAt(0).getUri();
    ClipDescription desc = clip.getDescription();
    if (uri != null && desc != null
        && (desc.hasMimeType("image/*") || current_image() != null))
    {
      _is_image = true;
      _label = _image_label;
      return;
    }
    CharSequence t = clip.getItemAt(0).getText();
    if (t == null || t.toString().trim().isEmpty())
      return;
    _text = t.toString();
    _label = make_label(_text);
  }

  static boolean is_sensitive(ClipDescription desc)
  {
    return ClipboardHistoryService.is_sensitive(desc);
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
