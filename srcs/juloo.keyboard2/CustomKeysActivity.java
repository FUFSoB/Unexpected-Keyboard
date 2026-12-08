package juloo.keyboard2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.prefs.LayoutsPreference;

/** Keys added to every layouts at once, see [CustomKey]. A layout is shown
    as a preview, the other layouts can be previewed too. A key is added with
    a key picker then placed by tapping the preview, on the left or on the
    right half of the key it goes next to. The position, what to do when the
    layout already has the key or when the key it goes next to is missing,
    how room is made and the layouts that get the key can be changed. */
public class CustomKeysActivity extends Activity
{
  public static final String EXTRA_TARGET = "target";
  public static final String EXTRA_KEY = "key";

  static final int MENU_UNDO = 1;
  static final int MENU_REDO = 2;
  static final int MENU_HELP = 3;

  /** What a tap on a preview does. */
  static final int MODE_NONE = 0; // Select an added key.
  static final int MODE_PLACING = 1; // Place the selected key.
  static final int MODE_COPY = 2; // Copy the swipes of a key.

  /** The model that is changed. It shows the layout of the single preview.
      */
  LayoutEditorModel _model;
  /** Layouts that can be previewed. */
  final List<String> _previews = new ArrayList<String>();
  /** Whether every layouts are shown, instead of [_model.target]. */
  boolean _show_all = false;
  /** Previews shown. */
  final List<Preview> _shown = new ArrayList<Preview>();
  ScrollView _scroll;
  LinearLayout _tabs;
  LinearLayout _preview_box;
  LinearLayout _banner;
  TextView _banner_text;
  LinearLayout _list;
  /** Contains [_details], the settings of the selected key. */
  LinearLayout _details_box;
  LinearLayout _details;
  /** [CustomKey.id] of the selected key, [null] if none. */
  String _selected = null;
  int _mode = MODE_NONE;
  /** [CustomKey.id] of the key just added and not placed yet, [null] if
      none. Its first placement is for all layouts, it's removed if the
      placement is cancelled. */
  String _new_key = null;
  /** Undo states saved with the activity, the most recent ones. */
  static final int SAVED_UNDO = 30;
  int _fg, _accent;

  /** A layout shown. */
  static final class Preview
  {
    LayoutEditorModel model;
    LayoutEditorView view;
    TextView status;
  }

  public static void start(Context ctx, String target, String key_id)
  {
    Intent i = new Intent(ctx, CustomKeysActivity.class);
    if (target != null)
      i.putExtra(EXTRA_TARGET, target);
    if (key_id != null)
      i.putExtra(EXTRA_KEY, key_id);
    ctx.startActivity(i);
  }

  @Override
  public void onCreate(Bundle saved)
  {
    super.onCreate(saved);
    TypedArray a = obtainStyledAttributes(new int[]{
      android.R.attr.textColorPrimary, android.R.attr.colorAccent });
    _fg = a.getColor(0, 0xFF808080);
    _accent = a.getColor(1, 0xFF3F51B5);
    a.recycle();
    SharedPreferences prefs;
    try { prefs = PreferenceManager.getDefaultSharedPreferences(this); }
    catch (Exception e) { finish(); return; } // Device locked
    init_previews(prefs);
    String target = getIntent().getStringExtra(EXTRA_TARGET);
    _selected = getIntent().getStringExtra(EXTRA_KEY);
    if (saved != null)
    {
      target = saved.getString("target", target);
      _selected = saved.getString("selected", _selected);
    }
    if (target == null || !LayoutOverrides.is_text_layout(target))
      target = _previews.get(0);
    else if (!_previews.contains(target))
      _previews.add(0, target);
    _model = new LayoutEditorModel(this, prefs, target);
    if (saved != null)
    {
      _model.restore_history(saved);
      _mode = saved.getInt("mode", MODE_NONE);
      _new_key = saved.getString("new_key", null);
    }
    // Every layouts at once, unless the editor is opened for one layout.
    _show_all = (saved != null) ? saved.getBoolean("show_all", false)
      : (getIntent().getStringExtra(EXTRA_TARGET) == null && _previews.size() > 1);
    setTitle(R.string.custom_keys_title);
    setContentView(build_views());
    refresh();
  }

  /** The changes might have been made in another activity. */
  @Override
  protected void onRestart()
  {
    super.onRestart();
    if (_model != null && _model.reload())
    {
      stop_mode();
      refresh();
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle out)
  {
    super.onSaveInstanceState(out);
    if (_model == null)
      return;
    _model.save_history(out);
    out.putBoolean("show_all", _show_all);
    out.putInt("mode", _mode);
    out.putString("new_key", _new_key);
    out.putString("target", _model.target);
    out.putString("selected", _selected);
  }

  /** The current layout and the user's layouts. */
  void init_previews(SharedPreferences prefs)
  {
    String current = Keyboard2.current_layout_id();
    if (current != null && LayoutOverrides.is_text_layout(current))
      _previews.add(current);
    for (String t : LayoutOverridesActivity.user_layouts(this, prefs).keySet())
      if (!_previews.contains(t) && LayoutOverrides.is_text_layout(t))
        _previews.add(t);
    if (_previews.isEmpty())
      _previews.add("latn_qwerty_us");
  }

  View build_views()
  {
    int pad = dp(12);
    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(LinearLayout.VERTICAL);
    outer.setFitsSystemWindows(true);
    // Banner shown while placing a key or copying swipes, above the page so
    // that it stays visible.
    _banner = new LinearLayout(this);
    _banner.setOrientation(LinearLayout.HORIZONTAL);
    _banner.setGravity(Gravity.CENTER_VERTICAL);
    _banner.setPadding(pad, dp(4), dp(4), dp(4));
    _banner.setBackground(rounded(LayoutEditorView.with_alpha(_accent, 0.15f), 0));
    _banner_text = text("", 14, _fg);
    _banner.addView(_banner_text, new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    Button cancel = new Button(this, null, android.R.attr.borderlessButtonStyle);
    cancel.setText(android.R.string.cancel);
    cancel.setOnClickListener(v -> cancel_mode());
    _banner.addView(cancel, wrap());
    LinearLayout.LayoutParams blp = match();
    blp.setMargins(pad, dp(4), pad, dp(4));
    outer.addView(_banner, blp);
    ScrollView scroll = new ScrollView(this);
    _scroll = scroll;
    outer.addView(scroll, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(pad, dp(4), pad, pad);
    scroll.addView(root);
    // The keys added, then the layouts, then the selected key.
    _list = new LinearLayout(this);
    _list.setOrientation(LinearLayout.VERTICAL);
    root.addView(_list, match());
    HorizontalScrollView tabs_scroll = new HorizontalScrollView(this);
    tabs_scroll.setHorizontalScrollBarEnabled(false);
    _tabs = new LinearLayout(this);
    _tabs.setOrientation(LinearLayout.HORIZONTAL);
    tabs_scroll.addView(_tabs);
    LinearLayout.LayoutParams tlp = match();
    tlp.topMargin = dp(8);
    root.addView(tabs_scroll, tlp);
    _preview_box = new LinearLayout(this);
    _preview_box.setOrientation(LinearLayout.VERTICAL);
    root.addView(_preview_box, match());
    _details_box = new LinearLayout(this);
    _details_box.setOrientation(LinearLayout.VERTICAL);
    root.addView(_details_box, match());
    build_tabs();
    build_previews();
    return outer;
  }

  /** Leave the placing or copying mode. */
  void stop_mode()
  {
    _mode = MODE_NONE;
    _new_key = null;
  }

  /** Back cancels like the banner's Cancel button, a key that was just added
      would otherwise stay. */
  @Override
  public void onBackPressed()
  {
    if (_mode != MODE_NONE)
      cancel_mode();
    else
      super.onBackPressed();
  }

  /** The Cancel button of the banner: a key that was just added and not
      placed is removed. */
  void cancel_mode()
  {
    CustomKey ck = (_new_key == null) ? null
      : _model.overrides.custom_key(_new_key);
    stop_mode();
    if (ck != null)
    {
      before_change();
      _model.overrides.custom_keys.remove(ck);
      _selected = null;
      changed();
      return;
    }
    refresh();
  }

  void build_tabs()
  {
    _tabs.removeAllViews();
    if (_previews.size() > 1)
      add_tab(getString(R.string.custom_keys_tab_all), _show_all, v -> {
        _show_all = true;
        show_previews();
      });
    for (final String t : _previews)
      add_tab(LayoutOverridesActivity.target_name(this, t),
          !_show_all && t.equals(_model.target), v -> {
            _show_all = false;
            _model.set_target(t);
            show_previews();
          });
  }

  void add_tab(String label, boolean selected, View.OnClickListener l)
  {
    TextView t = text(label, 14, selected ? _accent : _fg);
    t.setSingleLine(true);
    t.setGravity(Gravity.CENTER);
    t.setPadding(dp(14), dp(8), dp(14), dp(8));
    t.setBackground(rounded(LayoutEditorView.with_alpha(
            selected ? _accent : _fg, selected ? 0.18f : 0.06f), 0));
    if (selected)
      t.setTypeface(Typeface.DEFAULT_BOLD);
    t.setClickable(true);
    t.setOnClickListener(l);
    LinearLayout.LayoutParams lp = wrap();
    lp.setMargins(0, dp(4), dp(6), dp(4));
    _tabs.addView(t, lp);
  }

  void show_previews()
  {
    build_tabs();
    build_previews();
    refresh();
  }

  /** The single preview, or a smaller preview of every layouts. */
  void build_previews()
  {
    _preview_box.removeAllViews();
    _shown.clear();
    if (!_show_all)
    {
      add_preview(_model, null);
      return;
    }
    for (String t : _previews)
    {
      LayoutEditorModel m = t.equals(_model.target) ? _model
        : new LayoutEditorModel(_model, t);
      add_preview(m, LayoutOverridesActivity.target_name(this, t));
    }
  }

  void add_preview(LayoutEditorModel m, String title)
  {
    final Preview p = new Preview();
    p.model = m;
    if (title != null)
    {
      TextView tv = text(title, 13, LayoutEditorView.with_alpha(_fg, 0.85f));
      tv.setTypeface(Typeface.DEFAULT_BOLD);
      tv.setPadding(dp(4), dp(10), 0, dp(2));
      tv.setSingleLine(true);
      _preview_box.addView(tv, match());
    }
    p.view = new LayoutEditorView(this);
    p.view.set_compact(title != null);
    p.view.set_model(m, (row, col) -> preview_tapped(p, row, col));
    p.view.set_drag_listener(new LayoutEditorView.DragListener() {
      public boolean can_drag(int row, int col)
      {
        LayoutEditorModel.SlotInfo si = info(p.model, row, col);
        return _mode == MODE_NONE && si != null && si.custom != null;
      }
      public void drag_started(int row, int col)
      {
        // Only the highlight changes, the page must not move under the
        // finger.
        _selected = info(p.model, row, col).custom.id;
        for (Preview q : _shown)
          q.view.set_highlight(_selected);
      }
      public void drag_cancelled() { refresh_selection(); }

      public void dropped(int row, int col, boolean right_half)
      {
        place_at(p, row, col, right_half);
      }
    });
    _preview_box.addView(p.view, match());
    p.status = text("", 13, LayoutEditorView.with_alpha(_fg, 0.7f));
    p.status.setPadding(dp(4), dp(4), 0, 0);
    _preview_box.addView(p.status, match());
    _shown.add(p);
  }

  static LayoutEditorModel.SlotInfo info(LayoutEditorModel m, int row, int col)
  {
    if (m.infos == null || row >= m.infos.length || col >= m.infos[row].length)
      return null;
    return m.infos[row][col][0];
  }

  CustomKey selected()
  {
    return (_selected == null) ? null : _model.overrides.custom_key(_selected);
  }

  /** Update the views after a change. */
  void refresh()
  {
    invalidateOptionsMenu();
    for (Preview p : _shown)
    {
      if (p.model != _model)
        p.model.follow(_model);
      // The layout might change size.
      p.view.refresh();
    }
    refresh_selection();
  }

  /** Update the views after the selected key changed. */
  void refresh_selection()
  {
    CustomKey ck = selected();
    if (ck == null)
    {
      _selected = null;
      stop_mode();
    }
    for (Preview p : _shown)
    {
      p.view.set_highlight(_selected);
      p.view.set_insert_mode(_mode == MODE_PLACING);
      String st = preview_status(p.model, ck);
      p.status.setText(st);
      p.status.setVisibility(st.isEmpty() ? View.GONE : View.VISIBLE);
    }
    _banner.setVisibility(_mode != MODE_NONE ? View.VISIBLE : View.GONE);
    if (_mode != MODE_NONE)
      _banner_text.setText(getString(_mode == MODE_PLACING
            ? R.string.custom_keys_placing : R.string.custom_keys_copying,
            key_text(ck)));
    // Rebuilding the list and the details is slow, it's not done when only
    // the selection changed.
    String content = _model.target + "\n" + _model.overrides.serialize();
    if (content.equals(_list_content))
      show_selection_in_list();
    else
    {
      build_list();
      _details_cache.clear();
    }
    String details = _selected + "\n" + content;
    if (!details.equals(_details_content))
      show_details(ck, details);
    _list_content = content;
    _details_content = details;
  }

  /** What [_list] and [_details] show, see [refresh_selection]. */
  String _list_content = null;
  String _details_content = null;
  /** The rows of [_list] by [CustomKey.id] and their usual background. */
  final Map<String, View> _list_rows = new HashMap<String, View>();
  final Map<String, Drawable> _list_rows_bg = new HashMap<String, Drawable>();

  /** The details of the keys selected recently, they are shown again when
      selected again if nothing changed since. */
  static final class CachedDetails
  {
    final CustomKey key;
    final String content;
    final LinearLayout view;
    CachedDetails(CustomKey k, String c, LinearLayout v)
    { key = k; content = c; view = v; }
  }
  final List<CachedDetails> _details_cache = new ArrayList<CachedDetails>();

  void show_details(CustomKey ck, String content)
  {
    _details_box.removeAllViews();
    if (ck == null)
      return;
    LinearLayout v = null;
    for (CachedDetails c : _details_cache)
      // The views refer to [ck], which is replaced by undo.
      if (c.key == ck && c.content.equals(content))
        v = c.view;
    if (v == null)
    {
      v = new LinearLayout(this);
      v.setOrientation(LinearLayout.VERTICAL);
      _details = v;
      build_details(ck);
      _details_cache.add(new CachedDetails(ck, content, v));
      if (_details_cache.size() > 4)
        _details_cache.remove(0);
    }
    _details = v;
    _details_box.addView(v, match());
  }

  void show_selection_in_list()
  {
    for (Map.Entry<String, View> e : _list_rows.entrySet())
      e.getValue().setBackground(e.getKey().equals(_selected)
          ? rounded(LayoutEditorView.with_alpha(_accent, 0.12f), 0)
          : _list_rows_bg.get(e.getKey()));
  }

  /** The next tap on a preview places the key or copies swipes. The
      previews are scrolled into view. */
  void enter_mode(int mode)
  {
    _mode = mode;
    refresh_selection();
    scroll_to_previews();
  }

  void scroll_to_previews()
  {
    _scroll.post(() -> _scroll.smoothScrollTo(0,
          Math.max(0, _preview_box.getTop() - dp(56))));
  }

  /** What a preview shows about the selected key. */
  String preview_status(LayoutEditorModel m, CustomKey ck)
  {
    if (m.shown == null)
      return getString(R.string.layout_editor_unavailable);
    if (ck == null)
    {
      // Said once, under the last preview.
      if (_shown.isEmpty() || m != _shown.get(_shown.size() - 1).model)
        return "";
      return getString(_model.overrides.custom_keys.isEmpty()
          ? R.string.custom_keys_intro : R.string.custom_keys_select_hint);
    }
    CustomKeyInserter.Result r = m.insertions();
    CustomKeyInserter.Status st = (r == null) ? null : r.status(ck);
    return (st == null) ? "" : status_text(ck, st, m.target);
  }

  void build_list()
  {
    _list.removeAllViews();
    _list_rows.clear();
    _list_rows_bg.clear();
    add_header(_list, R.string.custom_keys_list_title);
    List<CustomKey> keys = _model.overrides.custom_keys;
    for (final CustomKey ck : keys)
    {
      View row = add_row(_list, key_text(ck), placement_text(ck, ck.place)
          + "\n" + layouts_summary(ck), ck.center());
      _list_rows.put(ck.id, row);
      _list_rows_bg.put(ck.id, row.getBackground());
      if (ck.id.equals(_selected))
        row.setBackground(rounded(LayoutEditorView.with_alpha(_accent, 0.12f), 0));
      row.setOnClickListener(v -> {
        _selected = ck.id.equals(_selected) ? null : ck.id;
        stop_mode();
        refresh_selection();
      });
    }
    View add = add_row(_list, getString(R.string.custom_keys_add), null, null);
    add.findViewById(android.R.id.icon_frame).setVisibility(View.VISIBLE);
    ImageView add_icon = (ImageView)add.findViewById(android.R.id.icon);
    add_icon.setVisibility(View.VISIBLE);
    add_icon.setImageResource(R.drawable.ic_pref_add);
    add.setOnClickListener(v -> add_key());
  }

  /** Settings of the selected key. */
  void build_details(final CustomKey ck)
  {
    _details.removeAllViews();
    if (ck == null)
      return;
    add_header(_details, 0).setText(getString(R.string.custom_keys_key_title,
          key_text(ck)));
    _details.addView(build_grid(ck), match());
    add_width_row(ck);
    add_row(_details, getString(R.string.custom_keys_copy_swipes),
        getString(R.string.custom_keys_copy_swipes_summary), null)
      .setOnClickListener(v -> enter_mode(MODE_COPY));
    add_header(_details, R.string.custom_keys_position_header);
    // In the tab of a layout with its own position, that position is
    // edited.
    final CustomKey.Placement place = edited_place(ck);
    if (place != ck.place)
      add_row(_details, getString(R.string.custom_keys_own_position,
            LayoutOverridesActivity.target_name(this, _model.target)),
          getString(R.string.custom_keys_own_position_edited), null)
        .setOnClickListener(v -> confirm_common_position(ck, _model.target));
    add_row(_details, getString(R.string.custom_keys_place),
        getString(R.string.custom_keys_place_summary), null)
      .setOnClickListener(v -> enter_mode(MODE_PLACING));
    add_row(_details, getString(R.string.custom_keys_anchor),
        anchor_text(place), null)
      .setOnClickListener(v -> choose_anchor(place, v));
    add_row(_details, getString(place.anchor == null
          ? R.string.custom_keys_position
          : R.string.custom_keys_position_otherwise),
        position_text(place), null)
      .setOnClickListener(v -> choose_row(place));
    for (final Map.Entry<String, CustomKey.Placement> e : ck.place_on.entrySet())
      if (e.getValue() != place)
      add_row(_details, getString(R.string.custom_keys_own_position,
            LayoutOverridesActivity.target_name(this, e.getKey())),
          placement_text(ck, e.getValue()) + "\n"
          + getString(R.string.custom_keys_own_position_hint), null)
          .setOnClickListener(v -> confirm_common_position(ck, e.getKey()));
    add_header(_details, R.string.custom_keys_conflicts);
    add_row(_details, getString(R.string.custom_keys_on_existing,
          key_text(ck)),
        getResources().getStringArray(R.array.custom_keys_existing)[ck.on_existing],
        null)
      .setOnClickListener(v -> choose_policy(ck, 0));
    if (ck.place.anchor != null || !ck.place_on.isEmpty())
      add_row(_details, no_anchor_title(ck),
          getResources().getStringArray(R.array.custom_keys_no_anchor)[ck.on_no_anchor],
          null)
        .setOnClickListener(v -> choose_policy(ck, 1));
    add_row(_details, getString(R.string.custom_keys_fit),
        getResources().getStringArray(R.array.custom_keys_fit)[ck.fit], null)
      .setOnClickListener(v -> choose_policy(ck, 2));
    add_row(_details, getString(R.string.custom_keys_layouts),
        layouts_summary(ck), null)
      .setOnClickListener(v -> choose_layouts(ck));
    // Order and removal.
    LinearLayout buttons = new LinearLayout(this);
    buttons.setOrientation(LinearLayout.HORIZONTAL);
    buttons.setGravity(Gravity.END);
    final List<CustomKey> keys = _model.overrides.custom_keys;
    final int i = keys.indexOf(ck);
    if (keys.size() > 1)
    {
      Button up = flat_button(R.string.custom_keys_earlier);
      up.setEnabled(i > 0);
      up.setOnClickListener(v -> reorder(ck, -1));
      buttons.addView(up, wrap());
      Button down = flat_button(R.string.custom_keys_later);
      down.setEnabled(i < keys.size() - 1);
      down.setOnClickListener(v -> reorder(ck, 1));
      buttons.addView(down, wrap());
    }
    Button del = flat_button(R.string.custom_keys_delete);
    del.setOnClickListener(v -> confirm_delete(ck));
    buttons.addView(del, wrap());
    _details.addView(buttons, match());
    if (keys.size() > 1)
    {
      TextView order = text(getString(R.string.custom_keys_order_hint), 12,
          LayoutEditorView.with_alpha(_fg, 0.7f));
      _details.addView(order, match());
    }
  }

  /** The values of the key: the middle is a tap, the others are swipes. */
  View build_grid(final CustomKey ck)
  {
    LinearLayout grid = new LinearLayout(this);
    grid.setOrientation(LinearLayout.VERTICAL);
    for (int r = 0; r < 3; r++)
    {
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      for (int c = 0; c < 3; c++)
      {
        final int dir = LayoutEditorActivity.GRID_DIRS[r * 3 + c];
        row.addView(build_cell(ck, dir), new LinearLayout.LayoutParams(0,
              dp(64), 1f));
      }
      grid.addView(row, match());
    }
    return grid;
  }

  View build_cell(final CustomKey ck, final int dir)
  {
    LinearLayout cell = new LinearLayout(this);
    cell.setOrientation(LinearLayout.VERTICAL);
    cell.setGravity(Gravity.CENTER);
    TextView label = text("", 22, _fg);
    label.setGravity(Gravity.CENTER);
    label.setMaxLines(1);
    KeyValue kv = value_of(ck.specs[dir]);
    KeyPicker.set_label(label, kv);
    if (kv != null && kv.getString().length() > 2)
      label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    String name = (kv == null) ? null : _model.name_of(kv);
    TextView caption = text(LayoutEditorActivity.DIR_ARROWS[dir] + " "
        + ((name == null) ? (kv == null ? getString(R.string.layout_editor_empty) : "") : name),
        11, LayoutEditorView.with_alpha(_fg, 0.7f));
    caption.setGravity(Gravity.CENTER);
    caption.setMaxLines(1);
    cell.addView(label, wrap());
    cell.addView(caption, wrap());
    cell.setBackground(rounded(LayoutEditorView.with_alpha(
            dir == 0 ? _accent : _fg, dir == 0 ? 0.08f : 0.05f), 0));
    cell.setClickable(true);
    cell.setContentDescription(caption.getText() + " " + label.getText());
    cell.setOnClickListener(v -> cell_clicked(ck, dir, v));
    LinearLayout frame = new LinearLayout(this);
    frame.setPadding(dp(2), dp(2), dp(2), dp(2));
    frame.addView(cell, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
    return frame;
  }

  void cell_clicked(final CustomKey ck, final int dir, View anchor)
  {
    if (ck.specs[dir] == null)
    {
      pick_value(ck, dir);
      return;
    }
    PopupMenu menu = new PopupMenu(this, anchor);
    menu.getMenu().add(0, 1, 0, R.string.layout_editor_choose);
    menu.getMenu().add(0, 2, 0, R.string.layout_editor_clear);
    menu.setOnMenuItemClickListener(item -> {
      if (item.getItemId() == 1)
        pick_value(ck, dir);
      else
      {
        before_change();
        ck.specs[dir] = null;
        changed();
      }
      return true;
    });
    menu.show();
  }

  void pick_value(final CustomKey ck, final int dir)
  {
    KeyPicker.show(this, spec -> {
      before_change();
      ck.specs[dir] = spec;
      changed();
    });
  }

  /** Add a key: choose it, then place it. */
  void add_key()
  {
    KeyPicker.show(this, spec -> {
      before_change();
      CustomKey ck = CustomKey.create();
      ck.specs[0] = spec;
      // Before the last key of the last row above the bottom row, which is
      // usually Backspace, until it's placed.
      ck.place.from_bottom = true;
      ck.place.row = 0;
      ck.place.from_end = true;
      ck.place.index = 1;
      _model.overrides.custom_keys.add(ck);
      _selected = ck.id;
      _mode = MODE_PLACING;
      _new_key = ck.id;
      changed();
      scroll_to_previews();
    });
  }

  /** A key on a preview is tapped: place the selected key there, copy the
      swipes of the key or select the added key tapped. */
  void preview_tapped(Preview p, int row, int col)
  {
    LayoutEditorModel.SlotInfo si = info(p.model, row, col);
    if (si == null)
      return;
    CustomKey ck = selected();
    switch (_mode)
    {
      case MODE_PLACING:
        if (ck != null)
          place_at(p, row, col, p.view._tap_right_half);
        return;
      case MODE_COPY:
        if (ck != null)
          copy_swipes(ck, p.model, row, col);
        return;
    }
    if (si.custom != null)
      _selected = si.custom.id.equals(_selected) ? null : si.custom.id;
    else if (_selected != null)
      toast(getString(R.string.custom_keys_tap_place_first));
    refresh_selection();
  }

  /** Place the selected key before the key at [row, col] on a preview, or
      after it. In the "All layouts" tab, the position is for all layouts,
      or for that layout if it has its own. In the tab of a layout, the user
      chooses. */
  void place_at(Preview pv, int row, int col, boolean right_half)
  {
    CustomKey ck = selected();
    if (ck == null)
      return;
    LayoutEditorModel.SlotInfo si = info(pv.model, row, col);
    if (si != null && si.custom == ck)
    {
      // Dropped on itself: nothing changes.
      if (_mode == MODE_PLACING)
        toast(getString(R.string.custom_keys_tap_other_key));
      refresh_selection();
      return;
    }
    CustomKey.Placement p = placement_at(pv.model, ck, row, col, right_half);
    if (p == null)
    {
      toast(getString(R.string.custom_keys_cant_place_here));
      refresh_selection();
      return;
    }
    // Next to a key added after it: it must be inserted after that key.
    List<CustomKey> keys = _model.overrides.custom_keys;
    CustomKey after = (si != null && si.custom != null
        && keys.indexOf(si.custom) > keys.indexOf(ck)) ? si.custom : null;
    boolean is_new = ck.id.equals(_new_key);
    stop_mode();
    String target = pv.model.target;
    if (is_new || _show_all || _previews.size() < 2)
    {
      set_placement(ck, p, target, !is_new && ck.place_on.containsKey(target),
          after);
      return;
    }
    ask_placement_scope(ck, p, target, after);
  }

  void ask_placement_scope(final CustomKey ck, final CustomKey.Placement p,
      final String target, final CustomKey after)
  {
    String layout = LayoutOverridesActivity.target_name(this, target);
    String[] items = new String[]{
      getString(R.string.custom_keys_scope_all),
      getString(R.string.custom_keys_scope_this, layout) };
    TextView title = text(getString(R.string.custom_keys_scope_title,
          placement_text(ck, p)), 16, _fg);
    title.setPadding(dp(24), dp(20), dp(24), dp(4));
    new AlertDialog.Builder(this)
      .setCustomTitle(title)
      .setItems(items, (d, which) -> set_placement(ck, p, target, which == 1,
            after))
      .setNegativeButton(android.R.string.cancel, (d, w) -> refresh_selection())
      .setOnCancelListener(d -> refresh_selection())
      .show();
  }

  /** [after] is a key added after [ck] that [ck] goes next to, [ck] is
      moved after it in the list. */
  void set_placement(CustomKey ck, CustomKey.Placement p, String target,
      boolean only_here, CustomKey after)
  {
    before_change();
    if (only_here)
      ck.place_on.put(target, p);
    else
    {
      ck.place = p;
      ck.place_on.remove(target);
    }
    if (after != null)
    {
      List<CustomKey> keys = _model.overrides.custom_keys;
      keys.remove(ck);
      keys.add(keys.indexOf(after) + 1, ck);
    }
    // Placed there: the layout gets the key.
    set_enabled(ck, target, true);
    changed();
  }

  /** Copy the swipes of a key on a preview to the selected key. The tap
      is kept. */
  void copy_swipes(CustomKey ck, LayoutEditorModel m, int row, int col)
  {
    if (m.infos == null || row >= m.infos.length || col >= m.infos[row].length)
      return;
    LayoutEditorModel.SlotInfo[] infos = m.infos[row][col];
    if (infos[0].custom == ck)
    {
      toast(getString(R.string.custom_keys_tap_other_key));
      return;
    }
    String[] specs = new String[9];
    int n = 0;
    for (int d = 1; d < 9; d++)
    {
      LayoutEditorModel.SlotInfo si = infos[d];
      KeyValue kv = si.visible();
      if (kv == null || LayoutEditorActivity.is_removed(kv))
        continue;
      specs[d] = (si.custom != null) ? si.custom.specs[d] : m.spec_of(kv);
      if (specs[d] == null)
        continue;
      // Keep showing it only if it's enabled, as on the key copied.
      if (si.custom == null && si.current != null && si.current_loc)
        specs[d] = "loc " + specs[d];
      n++;
    }
    stop_mode();
    if (n == 0)
    {
      toast(getString(R.string.custom_keys_no_swipes));
      refresh_selection();
      return;
    }
    before_change();
    for (int d = 1; d < 9; d++)
      ck.specs[d] = specs[d];
    changed();
  }

  /** Where a tap on a preview puts the key: next to the key tapped and,
      for the layouts that don't have it, at the same row and position.
      [null] if keys can't be added there. */
  CustomKey.Placement placement_at(LayoutEditorModel m, CustomKey ck, int row,
      int col, boolean right_half)
  {
    CustomKeyInserter.Result ins = m.insertions();
    if (ins == null || m.shown == null)
      return null;
    LayoutEditorModel.SlotInfo si = m.infos[row][col][0];
    String t = m.row_targets[row];
    int trow = m.row_trows[row];
    int[] cols;
    boolean bottom;
    KeyboardData base = m.bases.get(m.target);
    int n_rows = ins.layout.rows.size();
    if (m.target.equals(t))
    {
      cols = ins.layout_cols[trow];
      bottom = !base.bottom_row && trow == n_rows - 1;
    }
    else if (LayoutOverrides.BOTTOM_ROW.equals(t) && ins.bottom_cols != null)
    {
      cols = ins.bottom_cols;
      bottom = true;
    }
    else
      return null;
    if (col >= cols.length)
      return null; // The numpad.
    // Position in the row as it is when the key is inserted: without it and
    // without the keys added after it.
    int self = -1 - m.overrides.custom_keys.indexOf(ck);
    int pos = 0, size = 0;
    for (int c = 0; c < cols.length; c++)
    {
      boolean counted = cols[c] > self;
      if (c == col)
        pos = size + ((counted && right_half) ? 1 : 0);
      if (counted)
        size++;
    }
    CustomKey.Placement p = new CustomKey.Placement();
    p.bottom = bottom;
    if (!bottom)
    {
      // Counted from the bottom: the first rows are the number row on some
      // layouts.
      int n_body = base.bottom_row ? n_rows : n_rows - 1;
      p.from_bottom = true;
      p.row = Math.max(0, n_body - 1 - trow);
    }
    p.from_end = pos > size / 2;
    p.index = p.from_end ? size - pos : pos;
    // Next to the key tapped, unless it's a letter: letters are at different
    // places on other layouts, the row and position are used instead.
    String spec = null;
    if (si.custom != null)
      spec = si.custom.specs[0];
    else
    {
      KeyValue kv = (si.current != null) ? si.current : si.shown;
      if (kv != null && !LayoutEditorActivity.is_removed(kv) && !is_letter(kv))
        spec = m.spec_of(kv);
    }
    if (spec != null)
    {
      p.anchor = CustomKeyInserter.strip_loc(spec);
      p.after = right_half;
    }
    return p;
  }

  /** The conflict when the key it goes next to is missing. */
  String no_anchor_title(CustomKey ck)
  {
    return (ck.place.anchor != null)
      ? getString(R.string.custom_keys_on_no_anchor, anchor_name(ck.place.anchor))
      : getString(R.string.custom_keys_on_no_anchor_any);
  }

  static boolean is_letter(KeyValue kv)
  {
    switch (kv.getKind())
    {
      case Char: return Character.isLetter(kv.getChar());
      case String:
        String s = kv.getString();
        return !s.isEmpty() && Character.isLetter(s.codePointAt(0));
      default: return false;
    }
  }

  /** Width with buttons to change it in steps. */
  void add_width_row(final CustomKey ck)
  {
    View row = add_row(_details, getString(R.string.custom_keys_width),
        format_width(ck.width), null);
    row.setOnClickListener(v -> choose_width(ck));
    ViewGroup w = (ViewGroup)row.findViewById(android.R.id.widget_frame);
    if (w instanceof LinearLayout)
      ((LinearLayout)w).setOrientation(LinearLayout.HORIZONTAL);
    Button minus = small_button("−");
    minus.setEnabled(ck.width > 0.26f);
    minus.setOnClickListener(v -> step_width(ck, -0.25f));
    minus.setContentDescription(getString(R.string.custom_keys_narrower));
    Button plus = small_button("+");
    plus.setEnabled(ck.width < 3.99f);
    plus.setOnClickListener(v -> step_width(ck, 0.25f));
    plus.setContentDescription(getString(R.string.custom_keys_wider));
    w.addView(minus, wrap());
    w.addView(plus, wrap());
  }

  void step_width(CustomKey ck, float d)
  {
    float nw = Math.round((ck.width + d) * 4f) / 4f;
    if (nw < 0.25f || nw > 4f)
      return;
    before_change();
    ck.width = nw;
    changed();
  }

  void choose_width(final CustomKey ck)
  {
    final float[] widths = new float[]{ 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f };
    String[] items = new String[widths.length];
    int checked = -1;
    for (int i = 0; i < widths.length; i++)
    {
      items[i] = format_width(widths[i]);
      if (Math.abs(widths[i] - ck.width) < 0.01f)
        checked = i;
    }
    new AlertDialog.Builder(this)
      .setTitle(R.string.custom_keys_width)
      .setSingleChoiceItems(items, checked, (d, which) -> {
        d.dismiss();
        before_change();
        ck.width = widths[which];
        changed();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** The position edited by the details: the own position of the layout
      shown, if any, otherwise the position on all layouts. */
  CustomKey.Placement edited_place(CustomKey ck)
  {
    if (!_show_all)
    {
      CustomKey.Placement p = ck.place_on.get(_model.target);
      if (p != null)
        return p;
    }
    return ck.place;
  }

  void choose_anchor(final CustomKey.Placement place, View anchor)
  {
    PopupMenu menu = new PopupMenu(this, anchor);
    Menu m = menu.getMenu();
    m.add(0, 1, 0, R.string.custom_keys_anchor_choose);
    if (place.anchor != null)
    {
      m.add(1, 2, 0, R.string.custom_keys_anchor_before).setCheckable(true)
        .setChecked(!place.after);
      m.add(1, 3, 0, R.string.custom_keys_anchor_after).setCheckable(true)
        .setChecked(place.after);
      m.setGroupCheckable(1, true, true);
      m.add(0, 4, 0, R.string.custom_keys_anchor_none);
    }
    menu.setOnMenuItemClickListener(item -> {
      switch (item.getItemId())
      {
        case 1:
          KeyPicker.show(this, spec -> {
            before_change();
            place.anchor = CustomKeyInserter.strip_loc(spec);
            changed();
          });
          break;
        case 2: case 3:
          before_change();
          place.after = (item.getItemId() == 3);
          changed();
          break;
        case 4:
          before_change();
          place.anchor = null;
          changed();
          break;
      }
      return true;
    });
    menu.show();
  }

  /** Choose the row, then the position in the row. */
  void choose_row(final CustomKey.Placement place)
  {
    final List<CustomKey.Placement> rows = new ArrayList<CustomKey.Placement>();
    CustomKey.Placement b = new CustomKey.Placement();
    b.bottom = true;
    rows.add(b);
    for (int i = 0; i < 3; i++)
    {
      CustomKey.Placement p = new CustomKey.Placement();
      p.from_bottom = true; p.row = i;
      rows.add(p);
    }
    for (int i = 0; i < 2; i++)
    {
      CustomKey.Placement p = new CustomKey.Placement();
      p.from_bottom = false; p.row = i;
      rows.add(p);
    }
    String[] items = new String[rows.size()];
    int checked = -1;
    for (int i = 0; i < items.length; i++)
    {
      CustomKey.Placement p = rows.get(i);
      items[i] = row_text(p);
      if (p.bottom == place.bottom && (p.bottom
            || (p.from_bottom == place.from_bottom && p.row == place.row)))
        checked = i;
    }
    new AlertDialog.Builder(this)
      .setTitle(R.string.custom_keys_choose_row)
      .setSingleChoiceItems(items, checked, (d, which) -> {
        d.dismiss();
        choose_index(place, rows.get(which));
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void choose_index(final CustomKey.Placement place, final CustomKey.Placement row)
  {
    final List<int[]> choices = new ArrayList<int[]>(); // {from_end, index}
    for (int i = 0; i <= 4; i++)
      choices.add(new int[]{ 0, i });
    for (int i = 0; i <= 4; i++)
      choices.add(new int[]{ 1, i });
    String[] items = new String[choices.size()];
    int checked = -1;
    for (int i = 0; i < items.length; i++)
    {
      int[] c = choices.get(i);
      items[i] = index_text(c[0] == 1, c[1]);
      if ((c[0] == 1) == place.from_end && c[1] == place.index)
        checked = i;
    }
    new AlertDialog.Builder(this)
      .setTitle(R.string.custom_keys_choose_index)
      .setSingleChoiceItems(items, checked, (d, which) -> {
        d.dismiss();
        before_change();
        int[] c = choices.get(which);
        place.bottom = row.bottom;
        place.from_bottom = row.from_bottom;
        place.row = row.row;
        place.from_end = (c[0] == 1);
        place.index = c[1];
        changed();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void confirm_common_position(final CustomKey ck, final String layout)
  {
    new AlertDialog.Builder(this)
      .setMessage(getString(R.string.custom_keys_use_common_position,
            LayoutOverridesActivity.target_name(this, layout)))
      .setPositiveButton(android.R.string.ok, (d, w) -> {
        before_change();
        ck.place_on.remove(layout);
        changed();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** [which]: 0 the key is already there, 1 the key to put it next to is
      missing, 2 making room. */
  void choose_policy(final CustomKey ck, final int which)
  {
    int arr = (which == 0) ? R.array.custom_keys_existing
      : (which == 1) ? R.array.custom_keys_no_anchor : R.array.custom_keys_fit;
    int cur = (which == 0) ? ck.on_existing
      : (which == 1) ? ck.on_no_anchor : ck.fit;
    String title = (which == 0) ? getString(R.string.custom_keys_on_existing,
        key_text(ck))
      : (which == 1) ? no_anchor_title(ck)
      : getString(R.string.custom_keys_fit);
    new AlertDialog.Builder(this)
      .setTitle(title)
      .setSingleChoiceItems(getResources().getStringArray(arr), cur, (d, w) -> {
        d.dismiss();
        before_change();
        if (which == 0) ck.on_existing = w;
        else if (which == 1) ck.on_no_anchor = w;
        else ck.fit = w;
        changed();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** The user's layouts and the layouts chosen for the key, with what
      happens on each. */
  void choose_layouts(final CustomKey ck)
  {
    final List<String> ids = layouts_of(ck);
    String[] items = new String[ids.size()];
    final boolean[] checked = new boolean[ids.size()];
    final boolean[] initial = new boolean[ids.size()];
    for (int i = 0; i < ids.size(); i++)
    {
      String id = ids.get(i);
      KeyboardData base = _model.bases.get(id);
      checked[i] = (base != null) ? ck.enabled_on(base)
        : Boolean.TRUE.equals(ck.layouts.get(id));
      initial[i] = checked[i];
      String st = (base == null) ? getString(R.string.layout_editor_unavailable)
        : status_text(ck, status_if_enabled(ck, base), id);
      items[i] = LayoutOverridesActivity.target_name(this, id) + "\n" + st;
    }
    new AlertDialog.Builder(this)
      .setTitle(getString(R.string.custom_keys_layouts_title, key_text(ck)))
      .setMultiChoiceItems(items, checked, (d, w, c) -> checked[w] = c)
      .setPositiveButton(android.R.string.ok,
          (d, w) -> apply_layouts(ck, ids, initial, checked))
      .setNeutralButton(R.string.custom_keys_other_layouts, (d, w) -> {
        apply_layouts(ck, ids, initial, checked);
        choose_other_layouts(ck);
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** Every built-in layouts, without the details. */
  void choose_other_layouts(final CustomKey ck)
  {
    Resources res = getResources();
    final List<String> ids = new ArrayList<String>();
    List<String> labels = new ArrayList<String>();
    String[] entries = res.getStringArray(R.array.pref_layout_entries);
    List<String> names = LayoutsPreference.get_layout_names(res);
    for (int i = 0; i < names.size() && i < entries.length; i++)
    {
      String n = names.get(i);
      if (n.equals("system") || n.equals("custom")
          || !LayoutOverrides.is_text_layout(n))
        continue;
      ids.add(n);
      labels.add(entries[i]);
    }
    final boolean[] checked = new boolean[ids.size()];
    final boolean[] initial = new boolean[ids.size()];
    for (int i = 0; i < ids.size(); i++)
    {
      Boolean b = ck.layouts.get(ids.get(i));
      // Loading every layouts to know the default is slow, the kana flick
      // layout is the only one that doesn't get the keys by default.
      checked[i] = (b != null) ? b : default_enabled(ids.get(i));
      initial[i] = checked[i];
    }
    new AlertDialog.Builder(this)
      .setTitle(getString(R.string.custom_keys_layouts_title, key_text(ck)))
      .setMultiChoiceItems(labels.toArray(new String[0]), checked,
          (d, w, c) -> checked[w] = c)
      .setPositiveButton(android.R.string.ok,
          (d, w) -> apply_layouts(ck, ids, initial, checked))
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** Apply the choices that were changed in a dialog. */
  void apply_layouts(CustomKey ck, List<String> ids, boolean[] initial,
      boolean[] checked)
  {
    boolean any = false;
    for (int i = 0; i < ids.size(); i++)
      any |= initial[i] != checked[i];
    if (!any)
      return;
    before_change();
    for (int i = 0; i < ids.size(); i++)
      if (initial[i] != checked[i])
        set_enabled(ck, ids.get(i), checked[i]);
    changed();
  }

  /** Whether a layout gets the keys if the user didn't choose, without
      loading it: only the kana flick layout doesn't. Must match
      [CustomKey.enabled_by_default]. */
  static boolean default_enabled(String id)
  {
    return !id.equals("jpan_flick");
  }

  /** Remember the choice only if it's not the default. */
  void set_enabled(CustomKey ck, String id, boolean enabled)
  {
    KeyboardData base = _model.bases.get(id);
    boolean def = (base != null) ? CustomKey.enabled_by_default(base)
      : default_enabled(id);
    if (enabled == def)
      ck.layouts.remove(id);
    else
      ck.layouts.put(id, enabled);
  }

  /** The previewed layouts and the layouts with a choice of the user. */
  List<String> layouts_of(CustomKey ck)
  {
    List<String> ids = new ArrayList<String>(_previews);
    for (String id : ck.layouts.keySet())
      if (!ids.contains(id))
        ids.add(id);
    for (String id : ck.place_on.keySet())
      if (!ids.contains(id))
        ids.add(id);
    return ids;
  }

  /** What would happen on a layout if the key was added to it. */
  CustomKeyInserter.Status status_if_enabled(CustomKey ck, KeyboardData base)
  {
    LayoutOverrides o = _model.overrides.copy();
    o.custom_key(ck.id).layouts.put(base.layout_id, true);
    CustomKeyInserter.Result r = o.insertions(base, _model.bases);
    return (r == null) ? new CustomKeyInserter.Status(CustomKeyInserter.INVALID)
      : r.status(ck);
  }

  /** "On 3 of your 4 layouts" */
  String layouts_summary(CustomKey ck)
  {
    int on = 0, total = 0;
    for (String id : _previews)
    {
      KeyboardData base = _model.bases.get(id);
      if (base == null)
        continue;
      total++;
      CustomKeyInserter.Result r = _model.overrides.insertions(base, _model.bases);
      CustomKeyInserter.Status st = (r == null) ? null : r.status(ck);
      if (st != null && st.added())
        on++;
    }
    return getResources().getQuantityString(R.plurals.custom_keys_on_layouts,
        total, on, total);
  }

  void reorder(CustomKey ck, int delta)
  {
    List<CustomKey> keys = _model.overrides.custom_keys;
    int i = keys.indexOf(ck);
    int j = i + delta;
    if (i < 0 || j < 0 || j >= keys.size())
      return;
    before_change();
    keys.remove(i);
    keys.add(j, ck);
    changed();
  }

  void confirm_delete(final CustomKey ck)
  {
    new AlertDialog.Builder(this)
      .setMessage(getString(R.string.custom_keys_delete_confirm, key_text(ck)))
      .setPositiveButton(R.string.custom_keys_delete, (d, w) -> {
        before_change();
        _model.overrides.custom_keys.remove(ck);
        _selected = null;
        changed();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void before_change()
  {
    _model.before_change();
  }

  void changed()
  {
    _model.custom_keys_changed();
    refresh();
  }

  /** Texts */

  String key_text(CustomKey ck)
  {
    if (ck == null)
      return "";
    KeyValue kv = ck.center();
    if (kv == null)
      for (String s : ck.specs)
        if ((kv = value_of(s)) != null)
          break;
    if (kv == null)
      return "␣";
    String n = _model.name_of(kv);
    if (n != null && (Keyboard2View.uses_key_font(kv) || kv.getString().isEmpty()))
      return n;
    return kv.getString();
  }

  static KeyValue value_of(String spec)
  {
    if (spec == null)
      return null;
    try { return KeyValue.getKeyByName(CustomKeyInserter.strip_loc(spec)); }
    catch (Exception e) { return null; }
  }

  /** A key definition shown to the user. */
  String anchor_name(String spec)
  {
    KeyValue kv = value_of(spec);
    if (kv == null)
      return (spec == null) ? "" : spec;
    if (Keyboard2View.uses_key_font(kv) || kv.getString().isEmpty())
      return spec;
    return kv.getString();
  }

  String anchor_text(CustomKey.Placement p)
  {
    if (p.anchor == null)
      return getString(R.string.custom_keys_anchor_none_summary);
    return getString(p.after ? R.string.custom_keys_after
        : R.string.custom_keys_before, anchor_name(p.anchor));
  }

  String row_text(CustomKey.Placement p)
  {
    if (p.bottom)
      return getString(R.string.custom_keys_row_bottom);
    if (p.from_bottom)
      return (p.row == 0) ? getString(R.string.custom_keys_row_last)
        : getString(R.string.custom_keys_row_from_bottom, p.row + 1);
    return getString(R.string.custom_keys_row_from_top, p.row + 1);
  }

  String index_text(boolean from_end, int index)
  {
    Resources res = getResources();
    if (from_end)
      return (index == 0) ? getString(R.string.custom_keys_at_end)
        : res.getQuantityString(R.plurals.custom_keys_before_end, index, index);
    return (index == 0) ? getString(R.string.custom_keys_at_start)
      : res.getQuantityString(R.plurals.custom_keys_after_n, index, index);
  }

  String position_text(CustomKey.Placement p)
  {
    String s = row_text(p) + ", " + index_text(p.from_end, p.index);
    return s;
  }

  String placement_text(CustomKey ck, CustomKey.Placement p)
  {
    if (p.anchor == null)
      return position_text(p);
    return anchor_text(p) + " · " + ((ck.on_no_anchor == CustomKey.NO_ANCHOR_SKIP)
        ? getString(R.string.custom_keys_otherwise_skip)
        : getString(R.string.custom_keys_otherwise, lower_first(position_text(p))));
  }

  String status_text(CustomKey ck, CustomKeyInserter.Status st, String layout)
  {
    String key = key_text(ck);
    switch (st.code)
    {
      case CustomKeyInserter.ADDED:
        String r;
        if (st.by_anchor)
          r = getString(R.string.custom_keys_status_added,
              anchor_text(ck.placement(layout)));
        else if (st.row < 0)
          r = getString(R.string.custom_keys_status_added_bottom, st.col + 1);
        else
          r = getString(R.string.custom_keys_status_added_at, st.row + 1,
              st.col + 1);
        if (ck.place_on.containsKey(layout))
          r += " · " + getString(R.string.custom_keys_own_position_short);
        return r;
      case CustomKeyInserter.NOT_SUITABLE:
        return getString(R.string.custom_keys_status_not_suitable);
      case CustomKeyInserter.DISABLED:
        return getString(R.string.custom_keys_status_disabled);
      case CustomKeyInserter.EXISTS:
        return getString(st.exists_as_key ? R.string.custom_keys_status_exists_key
            : R.string.custom_keys_status_exists_swipe, key);
      case CustomKeyInserter.NO_ANCHOR:
        return getString(R.string.custom_keys_status_no_anchor,
            anchor_name(ck.placement(layout).anchor));
      default:
        return getString(R.string.custom_keys_status_invalid);
    }
  }

  static String lower_first(String s)
  {
    if (s.isEmpty())
      return s;
    return s.substring(0, 1).toLowerCase() + s.substring(1);
  }

  static String format_width(float w)
  {
    if (w == (int)w)
      return Integer.toString((int)w);
    return Float.toString(w);
  }

  @Override
  public boolean onCreateOptionsMenu(Menu menu)
  {
    MenuItem undo = menu.add(0, MENU_UNDO, 0, R.string.layout_editor_undo);
    undo.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
    menu.add(0, MENU_REDO, 0, R.string.custom_keys_redo);
    menu.add(0, MENU_HELP, 0, R.string.layout_editor_help_title);
    return true;
  }

  @Override
  public boolean onPrepareOptionsMenu(Menu menu)
  {
    if (_model != null)
    {
      menu.findItem(MENU_UNDO).setEnabled(!_model.undo_stack.isEmpty());
      menu.findItem(MENU_REDO).setEnabled(!_model.redo_stack.isEmpty());
    }
    return true;
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item)
  {
    switch (item.getItemId())
    {
      case MENU_UNDO:
        stop_mode();
        _model.undo();
        refresh();
        return true;
      case MENU_REDO:
        stop_mode();
        _model.redo();
        refresh();
        return true;
      case MENU_HELP:
        new AlertDialog.Builder(this)
          .setTitle(R.string.layout_editor_help_title)
          .setMessage(R.string.custom_keys_help)
          .setPositiveButton(android.R.string.ok, null)
          .show();
        return true;
    }
    return super.onOptionsItemSelected(item);
  }

  /** View utils */

  TextView add_header(LinearLayout parent, int title)
  {
    TextView t = (TextView)View.inflate(this, R.layout.pref_category, null);
    if (title != 0)
      t.setText(title);
    parent.addView(t);
    return t;
  }

  View add_row(LinearLayout parent, String title, String summary, KeyValue icon)
  {
    View v = View.inflate(this, R.layout.pref_row, null);
    ((TextView)v.findViewById(android.R.id.title)).setText(title);
    TextView s = (TextView)v.findViewById(android.R.id.summary);
    s.setText(summary);
    s.setVisibility(summary == null ? View.GONE : View.VISIBLE);
    ImageView iv = (ImageView)v.findViewById(android.R.id.icon);
    ViewGroup frame = (ViewGroup)v.findViewById(android.R.id.icon_frame);
    iv.setVisibility(View.GONE);
    if (icon == null)
      frame.setVisibility(View.GONE);
    else
    {
      // The key instead of an icon.
      TextView label = text("", 22, _accent);
      label.setMaxLines(1);
      KeyPicker.set_label(label, icon);
      if (icon.getString().length() > 2)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
      frame.addView(label, wrap());
    }
    v.setClickable(true);
    v.setFocusable(true);
    TypedValue tv = new TypedValue();
    if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true))
      v.setBackgroundResource(tv.resourceId);
    parent.addView(v, match());
    return v;
  }

  Button small_button(String label)
  {
    Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
    b.setText(label);
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
    b.setMinWidth(dp(48));
    b.setMinimumWidth(dp(48));
    b.setPadding(dp(8), 0, dp(8), 0);
    return b;
  }

  Button flat_button(int label)
  {
    Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
    b.setText(label);
    return b;
  }

  TextView text(String s, float sp, int color)
  {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    t.setTextColor(color);
    return t;
  }

  GradientDrawable rounded(int fill, int stroke)
  {
    GradientDrawable d = new GradientDrawable();
    d.setColor(fill);
    d.setCornerRadius(dp(8));
    if (stroke != 0)
      d.setStroke(dp(2), stroke);
    return d;
  }

  LinearLayout.LayoutParams match()
  {
    return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT);
  }

  LinearLayout.LayoutParams wrap()
  {
    return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT);
  }

  int dp(float v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        getResources().getDisplayMetrics());
  }

  void toast(String msg)
  {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
  }
}
