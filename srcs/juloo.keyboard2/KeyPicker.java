package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.prefs.ExtraKeysPreference;

/** A dialog for choosing a key to put on a layout, see [LayoutEditorActivity].
    The keys are grouped by kind and can be searched by name, description or
    symbol. Any key definition can also be typed, like in the custom layouts.
    */
public final class KeyPicker
{
  public interface Callback
  {
    /** [spec] is a key definition, as in the layouts. */
    void picked(String spec);
  }

  /** Groups of keys, in order. The keys of [ExtraKeysPreference] that are in
      none of these groups are added to the last group. */
  static final int[] GROUP_TITLES = new int[]{
    R.string.key_picker_group_editing,
    R.string.key_picker_group_navigation,
    R.string.key_picker_group_keyboard,
    R.string.key_picker_group_keys,
    R.string.key_picker_group_function_keys,
    R.string.key_picker_group_media,
    R.string.key_picker_group_japanese,
    R.string.key_picker_group_accents,
    R.string.key_picker_group_other,
  };

  static final String[][] GROUPS = new String[][]{
    { "copy", "paste", "cut", "selectAll", "pasteAsPlainText", "shareText",
      "undo", "redo", "backspace", "delete", "delete_word",
      "forward_delete_word", "autofill", "replaceText", "textAssist" },
    { "left", "right", "up", "down", "cursor_left", "cursor_right",
      "cursor_up", "cursor_down", "home", "end", "page_up", "page_down",
      "selection_mode" },
    { "switch_numeric", "switch_emoji", "switch_clipboard",
      "switch_greekmath", "switch_recent", "switch_forward",
      "switch_backward", "switch_text", "change_method",
      "change_method_prev", "change_method_next", "voice_typing",
      "voice_typing_chooser", "config", "private_mode", "change_dictionary",
      "hide_self", "toggle_split", "profile" },
    { "enter", "action", "space", "tab", "esc", "shift", "capslock", "ctrl",
      "alt", "meta", "fn", "compose", "insert", "menu", "print", "pause",
      "scroll_lock", "num_lock", "superscript", "subscript", "ordinal",
      "arrows", "box", "nbsp", "nnbsp", "zwj", "zwnj", "lrm", "rlm" },
    { "f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10", "f11",
      "f12", "f13", "f14", "f15", "f16", "f17", "f18", "f19", "f20", "f21",
      "f22", "f23", "f24" },
    { "media_play_pause", "media_previous", "media_next", "media_stop",
      "volume_up", "volume_down", "volume_mute" },
    { "ja_mode_kana", "ja_mode_latin", "ja_mode_number", "kana_modify",
      "ja_modify_or_switch", "latin_case_or_switch", "ja_space" },
    {}, // Accents, filled from [ExtraKeysPreference].
    {}, // Other keys of [ExtraKeysPreference].
  };

  /** Every key names that the picker shows, in order. */
  public static List<String> all_names()
  {
    Set<String> names = new LinkedHashSet<String>();
    for (String[] g : groups())
      for (String n : g)
        names.add(n);
    return new ArrayList<String>(names);
  }

  static List<String[]> _groups = null;

  static List<String[]> groups()
  {
    if (_groups != null)
      return _groups;
    Set<String> seen = new LinkedHashSet<String>();
    for (String[] g : GROUPS)
      for (String n : g)
        seen.add(n);
    List<String> accents = new ArrayList<String>();
    List<String> others = new ArrayList<String>();
    for (String n : ExtraKeysPreference.extra_keys)
    {
      if (seen.contains(n) || n.endsWith("_placeholder"))
        continue;
      if (n.startsWith("accent_") || n.startsWith("combining_"))
        accents.add(n);
      else
        others.add(n);
    }
    List<String[]> gs = new ArrayList<String[]>();
    for (int i = 0; i < GROUPS.length - 2; i++)
      gs.add(GROUPS[i]);
    gs.add(accents.toArray(new String[0]));
    gs.add(others.toArray(new String[0]));
    _groups = gs;
    return gs;
  }

  /** Description of a key, [null] if there's none. */
  public static String description(Resources res, String name)
  {
    int id = 0;
    switch (name)
    {
      case "backspace": id = R.string.key_descr_backspace; break;
      case "enter": id = R.string.key_descr_enter; break;
      case "action": id = R.string.key_descr_action; break;
      case "space": id = R.string.key_descr_space; break;
      case "shift": id = R.string.key_descr_shift; break;
      case "ctrl": id = R.string.key_descr_ctrl; break;
      case "alt": id = R.string.key_descr_alt; break;
      case "meta": id = R.string.key_descr_meta; break;
      case "fn": id = R.string.key_descr_fn; break;
      case "tab": id = R.string.key_descr_tab; break;
      case "esc": id = R.string.key_descr_esc; break;
      case "left": case "right": case "up": case "down":
        id = R.string.key_descr_arrow; break;
      case "cursor_left": case "cursor_right": case "cursor_up":
      case "cursor_down":
        id = R.string.key_descr_cursor_slider; break;
      case "selection_mode": id = R.string.key_descr_selection_mode; break;
      case "switch_numeric": id = R.string.key_descr_switch_numeric; break;
      case "switch_emoji": id = R.string.key_descr_switch_emoji; break;
      case "switch_recent": id = R.string.key_descr_switch_recent; break;
      case "switch_forward": id = R.string.key_descr_switch_forward; break;
      case "switch_backward": id = R.string.key_descr_switch_backward; break;
      case "switch_text": id = R.string.key_descr_switch_text; break;
      case "config": id = R.string.key_descr_config; break;
      case "hide_self": id = R.string.key_descr_hide_self; break;
      case "change_dictionary": id = R.string.key_descr_change_dictionary; break;
      case "f11": case "f12": return null;
    }
    if (id != 0)
      return res.getString(id);
    try { return ExtraKeysPreference.key_description(res, name); }
    catch (Exception e) { return null; }
  }

  /** Show [kv] in [v] with the font of the keyboard if needed. */
  public static void set_label(TextView v, KeyValue kv)
  {
    if (kv == null)
    {
      v.setText("");
      return;
    }
    v.setText(kv.getString());
    v.setTypeface(Keyboard2View.uses_key_font(kv) ?
        Theme.getKeyFont(v.getContext()) : Typeface.DEFAULT);
  }

  public static void show(final Context ctx, final Callback callback)
  {
    final Resources res = ctx.getResources();
    final Adapter adapter = new Adapter(ctx);
    LinearLayout content = new LinearLayout(ctx);
    content.setOrientation(LinearLayout.VERTICAL);
    final EditText search = new EditText(ctx);
    search.setHint(R.string.key_picker_search);
    search.setSingleLine(true);
    search.setInputType(InputType.TYPE_CLASS_TEXT
        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    int pad = dp(ctx, 16);
    LinearLayout.LayoutParams search_lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT);
    search_lp.setMargins(pad, dp(ctx, 8), pad, 0);
    content.addView(search, search_lp);
    ListView list = new ListView(ctx);
    list.setAdapter(adapter);
    list.setDivider(null);
    content.addView(list, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    final AlertDialog dialog = new AlertDialog.Builder(ctx)
      .setTitle(R.string.key_picker_title)
      .setView(content)
      .setNegativeButton(android.R.string.cancel, null)
      .create();
    search.addTextChangedListener(new TextWatcher()
        {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
          public void onTextChanged(CharSequence s, int a, int b, int c) {}
          public void afterTextChanged(Editable s)
          {
            adapter.filter(s.toString());
          }
        });
    list.setOnItemClickListener(new AdapterView.OnItemClickListener()
        {
          public void onItemClick(AdapterView<?> p, View v, int pos, long id)
          {
            Item it = adapter.getItem(pos);
            if (it.spec == null)
              return;
            dialog.dismiss();
            callback.picked(it.spec);
          }
        });
    dialog.show();
    // The list takes the height of the screen without resizing the dialog
    // while searching.
    dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
        (int)(res.getDisplayMetrics().heightPixels * 0.85f));
    dialog.getWindow().clearFlags(
        WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
  }

  /** A key, or a group title when [spec] is null. */
  static final class Item
  {
    final String spec;
    final String name;
    final String description;
    final KeyValue kv;
    /** Lower case text that is searched. */
    final String search;

    Item(String spec_, String name_, String descr, KeyValue kv_)
    {
      spec = spec_; name = name_; description = descr; kv = kv_;
      search = (name_ + " " + (descr == null ? "" : descr) + " "
          + (kv == null ? "" : kv.getString())).toLowerCase(Locale.ROOT);
    }
  }

  static final class Adapter extends BaseAdapter
  {
    final Context _ctx;
    final List<Item> _all = new ArrayList<Item>();
    List<Item> _shown;

    Adapter(Context ctx)
    {
      _ctx = ctx;
      Resources res = ctx.getResources();
      List<String[]> gs = groups();
      for (int g = 0; g < gs.size(); g++)
      {
        if (gs.get(g).length == 0)
          continue;
        _all.add(new Item(null, res.getString(GROUP_TITLES[g]), null, null));
        for (String n : gs.get(g))
        {
          KeyValue kv;
          try { kv = KeyValue.getKeyByName(n); }
          catch (Exception e) { continue; }
          _all.add(new Item(n, n, description(res, n), kv));
        }
      }
      _shown = _all;
    }

    void filter(String q)
    {
      String query = q.trim().toLowerCase(Locale.ROOT);
      if (query.equals(""))
      {
        _shown = _all;
        notifyDataSetChanged();
        return;
      }
      List<Item> r = new ArrayList<Item>();
      // Exact names first, then the other matches.
      List<Item> others = new ArrayList<Item>();
      KeyValue typed = null;
      try { typed = KeyValue.getKeyByName(q.trim()); }
      catch (Exception e) {}
      boolean typed_listed = false;
      for (Item it : _all)
      {
        if (it.spec == null)
          continue;
        if (it.kv != null && it.kv.equals(typed))
          typed_listed = true;
        if (it.name.toLowerCase(Locale.ROOT).equals(query)
            || (it.kv != null && it.kv.getString().equals(q.trim())))
          r.add(it);
        else if (it.search.contains(query))
          others.add(it);
      }
      // What's typed, a symbol or a key definition, unless it's one of the
      // keys listed.
      if (typed != null && !typed_listed)
        r.add(0, new Item(q.trim(),
              _ctx.getString(R.string.key_picker_use_typed, q.trim()),
              _ctx.getString(R.string.key_picker_use_typed_descr), typed));
      r.addAll(others);
      _shown = r;
      notifyDataSetChanged();
    }

    public int getCount() { return _shown.size(); }
    public Item getItem(int i) { return _shown.get(i); }
    public long getItemId(int i) { return i; }
    @Override
    public int getViewTypeCount() { return 2; }
    @Override
    public int getItemViewType(int i) { return _shown.get(i).spec == null ? 0 : 1; }
    @Override
    public boolean isEnabled(int i) { return _shown.get(i).spec != null; }

    public View getView(int i, View v, ViewGroup parent)
    {
      Item it = _shown.get(i);
      if (it.spec == null)
      {
        TextView t = (v instanceof TextView) ? (TextView)v
          : (TextView)View.inflate(_ctx, R.layout.pref_category, null);
        t.setText(it.name);
        return t;
      }
      ItemView iv = (v instanceof ItemView) ? (ItemView)v : new ItemView(_ctx);
      iv.set(it);
      return iv;
    }
  }

  static final class ItemView extends LinearLayout
  {
    final TextView _label;
    final TextView _name;
    final TextView _descr;

    ItemView(Context ctx)
    {
      super(ctx);
      setOrientation(HORIZONTAL);
      setGravity(Gravity.CENTER_VERTICAL);
      setMinimumHeight(dp(ctx, 52));
      int pad = dp(ctx, 16);
      setPadding(pad, dp(ctx, 6), pad, dp(ctx, 6));
      _label = new TextView(ctx);
      _label.setGravity(Gravity.CENTER);
      _label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
      _label.setMaxLines(1);
      addView(_label, new LayoutParams(dp(ctx, 56),
            ViewGroup.LayoutParams.WRAP_CONTENT));
      LinearLayout texts = new LinearLayout(ctx);
      texts.setOrientation(VERTICAL);
      texts.setPadding(dp(ctx, 12), 0, 0, 0);
      _name = new TextView(ctx);
      _name.setTextAppearance(ctx, android.R.style.TextAppearance_Medium);
      _descr = new TextView(ctx);
      _descr.setTextAppearance(ctx, android.R.style.TextAppearance_Small);
      // Descriptions might contain symbols of the keyboard's font.
      _descr.setTypeface(Theme.getKeyFont(ctx));
      texts.addView(_name);
      texts.addView(_descr);
      addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    void set(Item it)
    {
      set_label(_label, it.kv);
      _name.setText(it.name);
      _descr.setText(it.description);
      _descr.setVisibility(it.description == null ? GONE : VISIBLE);
    }
  }

  static int dp(Context ctx, float v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        ctx.getResources().getDisplayMetrics());
  }
}
