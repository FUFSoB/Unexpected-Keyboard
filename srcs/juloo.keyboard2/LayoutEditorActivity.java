package juloo.keyboard2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.TypedArray;
import android.graphics.Typeface;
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
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;

/** Change the keys of a layout: tap a key on the layout, then one of its
    positions (the center or a swipe) to choose another key for it, move it
    to another position, clear it or restore it. The layout is shown as it is
    on the keyboard, with the bottom row, the number row and the keys added
    from the "Add keys to the keyboard" option, which can be moved too. The
    changes are saved immediately, see [LayoutOverrides]. */
public class LayoutEditorActivity extends Activity
{
  public static final String EXTRA_TARGET = "target";

  static final int MENU_UNDO = 1;
  static final int MENU_RESET = 2;
  static final int MENU_HELP = 3;
  static final int MENU_REDO = 4;

  /** Positions in the grid of the selected key, by grid cell. */
  static final int[] GRID_DIRS = new int[]{ 1, 7, 2, 5, 0, 6, 3, 8, 4 };
  /** Arrows shown in the grid, by direction. */
  static final String[] DIR_ARROWS = new String[]{
    "•", "↖", "↗", "↙", "↘", "←", "→", "↑", "↓" };

  LayoutEditorModel _model;
  LayoutEditorView _view;
  TextView _status;
  TextView _key_title;
  LinearLayout _grid;
  TextView[] _cell_labels = new TextView[9];
  TextView[] _cell_captions = new TextView[9];
  View[] _cells = new View[9];
  LinearLayout _banner;
  TextView _banner_text;
  TextView _legend;
  int _sel_row = -1;
  int _sel_col = -1;
  /** Position being moved, [null] if not moving. */
  LayoutEditorModel.SlotInfo _move_src = null;
  int _move_row, _move_col, _move_dir;
  boolean _move_copy = false;
  int _fg, _accent;

  public static void start(Context ctx, String target)
  {
    Intent i = new Intent(ctx, LayoutEditorActivity.class)
      .putExtra(EXTRA_TARGET, target);
    ctx.startActivity(i);
  }

  @Override
  public void onCreate(Bundle saved)
  {
    super.onCreate(saved);
    String target = getIntent().getStringExtra(EXTRA_TARGET);
    if (target == null)
    {
      finish();
      return;
    }
    TypedArray a = obtainStyledAttributes(new int[]{
      android.R.attr.textColorPrimary, android.R.attr.colorAccent });
    _fg = a.getColor(0, 0xFF808080);
    _accent = a.getColor(1, 0xFF3F51B5);
    a.recycle();
    SharedPreferences prefs;
    try { prefs = PreferenceManager.getDefaultSharedPreferences(this); }
    catch (Exception e) { finish(); return; } // Device locked
    _model = new LayoutEditorModel(this, prefs, target);
    setTitle(LayoutOverridesActivity.target_name(this, target));
    if (saved != null)
    {
      _model.restore_history(saved);
      _sel_row = saved.getInt("sel_row", -1);
      _sel_col = saved.getInt("sel_col", -1);
    }
    setContentView(build_views());
    refresh();
  }

  /** The keys added to all layouts might have been changed. */
  @Override
  protected void onRestart()
  {
    super.onRestart();
    if (_model == null)
      return;
    String shape = layout_shape();
    if (_model.reload())
    {
      _move_src = null;
      // Custom keys might have been added or removed, the selection would
      // point to an other key.
      if (!shape.equals(layout_shape()))
        _sel_row = _sel_col = -1;
      refresh();
    }
  }

  /** The number of keys on each row, to detect that the selection might
      point to an other key after the layout changed. */
  String layout_shape()
  {
    if (_model.infos == null)
      return "";
    StringBuilder b = new StringBuilder();
    for (LayoutEditorModel.SlotInfo[][] row : _model.infos)
      b.append(row.length).append(',');
    return b.toString();
  }

  @Override
  protected void onSaveInstanceState(Bundle out)
  {
    super.onSaveInstanceState(out);
    if (_model == null)
      return;
    _model.save_history(out);
    out.putInt("sel_row", _sel_row);
    out.putInt("sel_col", _sel_col);
  }

  View build_views()
  {
    int pad = dp(12);
    ScrollView scroll = new ScrollView(this);
    scroll.setFitsSystemWindows(true);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(pad, pad, pad, pad);
    scroll.addView(root);
    if (_model.shown == null)
    {
      TextView t = text(getString(R.string.layout_editor_unavailable), 16, _fg);
      root.addView(t);
      Button b = new Button(this);
      b.setText(R.string.layout_editor_reset);
      b.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { confirm_reset(); }
      });
      root.addView(b, wrap());
      return scroll;
    }
    // Banner shown while moving a key.
    _banner = new LinearLayout(this);
    _banner.setOrientation(LinearLayout.HORIZONTAL);
    _banner.setGravity(Gravity.CENTER_VERTICAL);
    _banner.setPadding(pad, dp(4), dp(4), dp(4));
    _banner.setBackground(rounded(LayoutEditorView.with_alpha(_accent, 0.15f), 0, false));
    _banner_text = text("", 14, _fg);
    _banner.addView(_banner_text, new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    Button cancel = new Button(this, null, android.R.attr.borderlessButtonStyle);
    cancel.setText(android.R.string.cancel);
    cancel.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { stop_moving(); }
    });
    _banner.addView(cancel, wrap());
    _banner.setVisibility(View.GONE);
    // The layout. The banner is below it, the layout doesn't move when the
    // banner appears.
    _view = new LayoutEditorView(this);
    _view.set_model(_model, new LayoutEditorView.Listener() {
      public void key_selected(int row, int col) { select_key(row, col); }
    });
    root.addView(_view, match());
    LinearLayout.LayoutParams blp = match();
    blp.topMargin = dp(6);
    root.addView(_banner, blp);
    _legend = text(getString(R.string.layout_editor_legend), 12,
        LayoutEditorView.with_alpha(_fg, 0.7f));
    _legend.setPadding(0, dp(6), 0, 0);
    root.addView(_legend, match());
    // The positions of the selected key.
    _key_title = text("", 15, _fg);
    _key_title.setTypeface(Typeface.DEFAULT_BOLD);
    _key_title.setPadding(0, dp(16), 0, dp(4));
    root.addView(_key_title, match());
    _status = text("", 13, LayoutEditorView.with_alpha(_fg, 0.7f));
    _status.setPadding(0, 0, 0, dp(8));
    root.addView(_status, match());
    _grid = new LinearLayout(this);
    _grid.setOrientation(LinearLayout.VERTICAL);
    for (int r = 0; r < 3; r++)
    {
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      for (int c = 0; c < 3; c++)
        row.addView(build_cell(r * 3 + c), new LinearLayout.LayoutParams(0,
              dp(80), 1f));
      _grid.addView(row, match());
    }
    root.addView(_grid, match());
    TextView help = text(getString(R.string.layout_editor_help), 13,
        LayoutEditorView.with_alpha(_fg, 0.7f));
    help.setPadding(0, dp(16), 0, 0);
    root.addView(help, match());
    return scroll;
  }

  View build_cell(final int i)
  {
    LinearLayout cell = new LinearLayout(this);
    cell.setOrientation(LinearLayout.VERTICAL);
    cell.setGravity(Gravity.CENTER);
    cell.setPadding(dp(4), dp(2), dp(4), dp(2));
    TextView label = text("", 24, _fg);
    label.setGravity(Gravity.CENTER);
    label.setMaxLines(1);
    TextView caption = text("", 11, LayoutEditorView.with_alpha(_fg, 0.7f));
    caption.setGravity(Gravity.CENTER);
    caption.setMaxLines(2);
    cell.addView(label, wrap());
    cell.addView(caption, wrap());
    cell.setClickable(true);
    cell.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { cell_clicked(i, v); }
    });
    // Margin between the cells.
    LinearLayout frame = new LinearLayout(this);
    frame.setPadding(dp(2), dp(2), dp(2), dp(2));
    frame.addView(cell, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
    _cells[i] = cell;
    _cell_labels[i] = label;
    _cell_captions[i] = caption;
    return frame;
  }

  /** Update the views after a change. */
  void refresh()
  {
    invalidateOptionsMenu();
    if (_view == null || _model.shown == null)
      return;
    if (_sel_row >= _model.infos.length
        || (_sel_row >= 0 && _sel_col >= _model.infos[_sel_row].length))
      _sel_row = _sel_col = -1;
    _view.set_selection(_sel_row, _sel_col);
    _view.refresh();
    _banner.setVisibility(_move_src == null ? View.GONE : View.VISIBLE);
    _legend.setVisibility(_move_src == null ? View.VISIBLE : View.GONE);
    if (_move_src != null)
    {
      _banner_text.setText(getString(_move_copy ?
            R.string.layout_editor_copying : R.string.layout_editor_moving,
            text_of(_move_src.visible())));
      _view.set_move_source(_move_row, _move_col, _move_dir);
    }
    else
      _view.set_move_source(-1, -1, -1);
    if (_sel_row < 0)
    {
      _key_title.setText(R.string.layout_editor_select_key);
      _status.setText("");
      _grid.setVisibility(View.GONE);
      return;
    }
    _grid.setVisibility(View.VISIBLE);
    LayoutEditorModel.SlotInfo[] infos = _model.infos[_sel_row][_sel_col];
    _key_title.setText(getString(R.string.layout_editor_key_title,
          text_of(infos[0].visible())));
    _status.setText(key_status(infos[0]));
    for (int i = 0; i < 9; i++)
      refresh_cell(i, infos[GRID_DIRS[i]]);
  }

  /** Where the selected key comes from, for the rows shared by every
      layouts. */
  String key_status(LayoutEditorModel.SlotInfo si)
  {
    if (si.custom != null)
      return getString(R.string.layout_editor_key_custom);
    if (si.slot == null)
      return getString(R.string.layout_editor_key_fixed);
    if (!si.slot.target.equals(_model.target))
      return getString(R.string.layout_editor_key_shared,
          LayoutOverridesActivity.target_name(this, si.slot.target));
    return getString(R.string.layout_editor_key_hint);
  }

  void refresh_cell(int i, LayoutEditorModel.SlotInfo si)
  {
    int dir = GRID_DIRS[i];
    KeyValue kv = si.visible();
    KeyPicker.set_label(_cell_labels[i], kv);
    int color = _fg;
    String status = null;
    if (si.overridden)
    {
      status = getString(kv == null ? R.string.layout_editor_cleared
          : R.string.layout_editor_changed);
      color = _accent;
    }
    else if (si.custom != null && kv != null)
    {
      status = getString(R.string.layout_editor_custom);
      color = _accent;
    }
    else if (si.is_auto())
    {
      status = getString(R.string.layout_editor_auto);
      color = LayoutEditorView.with_alpha(_fg, 0.55f);
    }
    else if (si.is_hidden())
    {
      status = getString(R.string.layout_editor_hidden);
      color = LayoutEditorView.with_alpha(_fg, 0.35f);
    }
    else if (kv == null)
      status = getString(R.string.layout_editor_empty);
    else if (is_removed(kv))
    {
      status = getString(R.string.layout_editor_removed);
      color = LayoutEditorView.with_alpha(_fg, 0.35f);
    }
    String name = is_removed(kv) ? null : _model.name_of(kv);
    String caption = DIR_ARROWS[dir] + " "
      + ((name == null) ? "" : name)
      + ((status == null) ? "" : ((name == null) ? "" : "\n") + status);
    _cell_labels[i].setTextColor(color);
    _cell_labels[i].setTextSize(TypedValue.COMPLEX_UNIT_SP,
        (kv != null && kv.getString().length() > 2) ? 16 : 24);
    _cell_captions[i].setText(caption);
    boolean is_src = (_move_src != null && _move_row == _sel_row
        && _move_col == _sel_col && _move_dir == dir);
    _cells[i].setBackground(rounded(
          LayoutEditorView.with_alpha(dir == 0 ? _accent : _fg, dir == 0 ? 0.08f : 0.05f),
          (si.overridden || is_src) ? _accent : 0, is_src));
    _cells[i].setContentDescription(_cell_captions[i].getText() + " "
        + _cell_labels[i].getText());
  }

  /** Positions kept empty on purpose by the layout, for example the corners
      of the flick keys so that diagonal swipes pick the nearest kana. */
  static boolean is_removed(KeyValue kv)
  {
    return kv != null && kv.getKind() == KeyValue.Kind.Placeholder
      && kv.getPlaceholder() == KeyValue.Placeholder.REMOVED;
  }

  /** A key in a text. The symbols drawn with the keyboard's font are shown
      by name. */
  String text_of(KeyValue kv)
  {
    if (kv == null)
      return "␣";
    if (Keyboard2View.uses_key_font(kv) || kv.getString().isEmpty())
    {
      String n = _model.name_of(kv);
      if (n != null)
        return n;
    }
    return kv.getString();
  }

  void select_key(int row, int col)
  {
    _sel_row = row;
    _sel_col = col;
    refresh();
  }

  void cell_clicked(int i, View anchor)
  {
    if (_sel_row < 0)
      return;
    final LayoutEditorModel.SlotInfo si =
      _model.infos[_sel_row][_sel_col][GRID_DIRS[i]];
    if (_move_src != null)
    {
      finish_moving(si);
      return;
    }
    if (si.custom != null)
    {
      CustomKeysActivity.start(this, _model.target, si.custom.id);
      return;
    }
    if (si.slot == null)
    {
      toast(getString(R.string.layout_editor_key_fixed));
      return;
    }
    final int dir = GRID_DIRS[i];
    PopupMenu menu = new PopupMenu(this, anchor);
    Menu m = menu.getMenu();
    boolean has_value = si.visible() != null;
    boolean movable = has_value && _model.value_of(si) != null;
    m.add(0, 1, 0, R.string.layout_editor_choose);
    if (movable)
    {
      m.add(0, 2, 0, R.string.layout_editor_move);
      m.add(0, 3, 0, R.string.layout_editor_copy);
    }
    if (si.is_hidden() && si.current_loc)
      m.add(0, 4, 0, R.string.layout_editor_always_show);
    if (si.current != null && !is_removed(si.current))
      m.add(0, 5, 0, R.string.layout_editor_clear);
    if (si.overridden)
      m.add(0, 6, 0, R.string.layout_editor_restore);
    menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
      public boolean onMenuItemClick(MenuItem item)
      {
        switch (item.getItemId())
        {
          case 1: choose_key(si); break;
          case 2: start_moving(si, dir, false); break;
          case 3: start_moving(si, dir, true); break;
          case 4:
            _model.assign(si, _model.value_of(si).with_loc(false));
            refresh();
            break;
          case 5:
            _model.assign(si, LayoutOverrides.Value.EMPTY);
            refresh();
            break;
          case 6:
            _model.restore(si);
            refresh();
            break;
        }
        return true;
      }
    });
    menu.show();
  }

  void choose_key(final LayoutEditorModel.SlotInfo si)
  {
    KeyPicker.show(this, new KeyPicker.Callback() {
      public void picked(String spec)
      {
        _model.assign(si, LayoutOverrides.Value.of_spec(spec));
        refresh();
      }
    });
  }

  void start_moving(LayoutEditorModel.SlotInfo si, int dir, boolean copy)
  {
    _move_src = si;
    _move_row = _sel_row;
    _move_col = _sel_col;
    _move_dir = dir;
    _move_copy = copy;
    refresh();
  }

  void stop_moving()
  {
    _move_src = null;
    refresh();
  }

  void finish_moving(final LayoutEditorModel.SlotInfo dst)
  {
    final LayoutEditorModel.SlotInfo src = _move_src;
    if (dst.slot == null)
    {
      toast(getString(R.string.layout_editor_key_fixed));
      return;
    }
    if (dst.slot.equals(src.slot))
    {
      stop_moving();
      return;
    }
    String st = src.slot.target, dt = dst.slot.target;
    boolean src_shared = LayoutOverrides.is_shared_row(st);
    boolean dst_shared = LayoutOverrides.is_shared_row(dt);
    if (st.equals(dt) || (!src_shared && !dst_shared))
    {
      do_move(src, dst, _move_copy);
      return;
    }
    // Moving between a row shared by all the layouts and this layout.
    String msg = "";
    if (src_shared && !_move_copy && !src.is_auto())
      msg += getString(R.string.layout_editor_move_from_shared,
          LayoutOverridesActivity.target_name(this, st)) + "\n\n";
    if (dst_shared)
      msg += getString(R.string.layout_editor_move_to_shared,
          LayoutOverridesActivity.target_name(this, dt));
    // Copying from a shared row doesn't change the other layouts.
    if (msg.isEmpty())
    {
      do_move(src, dst, _move_copy);
      return;
    }
    AlertDialog.Builder b = new AlertDialog.Builder(this)
      .setMessage(msg.trim())
      .setNegativeButton(android.R.string.cancel, null);
    if (_move_copy || src.is_auto() || !src_shared)
      b.setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) { do_move(src, dst, _move_copy); }
      });
    else
    {
      b.setPositiveButton(R.string.layout_editor_move_button, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) { do_move(src, dst, false); }
      });
      b.setNeutralButton(R.string.layout_editor_copy_button, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) { do_move(src, dst, true); }
      });
    }
    b.show();
  }

  void do_move(LayoutEditorModel.SlotInfo src, LayoutEditorModel.SlotInfo dst,
      boolean copy)
  {
    if (!_model.move(src, dst, copy))
      toast(getString(R.string.layout_editor_cant_move));
    _move_src = null;
    refresh();
  }

  @Override
  public boolean onCreateOptionsMenu(Menu menu)
  {
    MenuItem undo = menu.add(0, MENU_UNDO, 0, R.string.layout_editor_undo);
    undo.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
    menu.add(0, MENU_REDO, 0, R.string.custom_keys_redo);
    menu.add(0, MENU_RESET, 0, R.string.layout_editor_reset);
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
      menu.findItem(MENU_RESET).setEnabled(_model.overrides.count(_model.target)
          + _model.overrides.shared_refs(_model.target) > 0);
    }
    return true;
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item)
  {
    switch (item.getItemId())
    {
      case MENU_UNDO:
      case MENU_REDO:
      {
        _move_src = null;
        String shape = layout_shape();
        if (item.getItemId() == MENU_UNDO)
          _model.undo();
        else
          _model.redo();
        if (!shape.equals(layout_shape()))
          _sel_row = _sel_col = -1;
        refresh();
        return true;
      }
      case MENU_RESET:
        confirm_reset();
        return true;
      case MENU_HELP:
        new AlertDialog.Builder(this)
          .setTitle(R.string.layout_editor_help_title)
          .setMessage(getString(R.string.layout_editor_help) + "\n\n"
              + getString(R.string.layout_editor_legend))
          .setPositiveButton(android.R.string.ok, null)
          .show();
        return true;
    }
    return super.onOptionsItemSelected(item);
  }

  void confirm_reset()
  {
    new AlertDialog.Builder(this)
      .setTitle(R.string.layout_editor_reset)
      .setMessage(getString(R.string.layout_editor_reset_confirm,
            LayoutOverridesActivity.target_name(this, _model.target)))
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w)
        {
          _move_src = null;
          _model.reset_target();
          if (_view == null)
            finish();
          else
            refresh();
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** View utils */

  TextView text(String s, float sp, int color)
  {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    t.setTextColor(color);
    return t;
  }

  GradientDrawable rounded(int fill, int stroke, boolean dashed)
  {
    GradientDrawable d = new GradientDrawable();
    d.setColor(fill);
    d.setCornerRadius(dp(8));
    if (stroke != 0)
    {
      if (dashed)
        d.setStroke(dp(2), stroke, dp(4), dp(3));
      else
        d.setStroke(dp(2), stroke);
    }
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
