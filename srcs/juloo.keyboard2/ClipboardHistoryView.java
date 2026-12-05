package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import juloo.keyboard2.ClipboardHistoryService.Clip;

public final class ClipboardHistoryView extends NonScrollListView
  implements ClipboardHistoryService.OnClipboardHistoryChange
{
  List<Clip> _history;
  ClipboardHistoryService _service;
  ClipboardEntriesAdapter _adapter;

  public ClipboardHistoryView(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    _history = Collections.emptyList();
    _adapter = this.new ClipboardEntriesAdapter();
    _service = ClipboardHistoryService.get_service(ctx);
    if (_service != null)
      _history = _service.clear_expired_and_get_history();
    setAdapter(_adapter);
    setOnItemClickListener(new AdapterView.OnItemClickListener() {
      @Override
      public void onItemClick(AdapterView<?> _p, View _v, int pos, long _id)
      {
        paste_entry(pos);
      }
    });
  }

  /** The history entry at index [pos] is removed from the history and added to
      the list of pinned clipboards. */
  public void pin_entry(int pos)
  {
    _service.pin(_history.get(pos));
  }

  /** Send the specified entry to the editor. */
  public void paste_entry(int pos)
  {
    ClipboardHistoryService.paste(_history.get(pos));
  }

  public void remove_entry(int pos)
  {
    _service.remove_history_entry(_history.get(pos));
  }

  /** Ask for confirmation and clear the history. */
  public static void confirm_clear(View v)
  {
    final ClipboardHistoryService service =
      ClipboardHistoryService.get_service(v.getContext());
    if (service == null)
      return;
    AlertDialog d = Utils.ime_dialog_builder(v.getContext())
      .setTitle(R.string.clipboard_clear_history_confirm)
      .setPositiveButton(R.string.clipboard_remove_confirmed,
          new DialogInterface.OnClickListener(){
            public void onClick(DialogInterface _dialog, int _which)
            {
              service.clear_history();
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .create();
    Utils.show_dialog_on_ime(d, v.getWindowToken());
  }

  @Override
  public void on_clipboard_history_change()
  {
    update_data();
  }

  @Override
  protected void onAttachedToWindow()
  {
    super.onAttachedToWindow();
    if (_service != null)
      _service.add_on_clipboard_history_change(this);
  }

  @Override
  protected void onDetachedFromWindow()
  {
    super.onDetachedFromWindow();
    if (_service != null)
      _service.remove_on_clipboard_history_change(this);
  }

  @Override
  protected void onWindowVisibilityChanged(int visibility)
  {
    if (visibility == View.VISIBLE)
      update_data();
  }

  void update_data()
  {
    if (_service == null)
      return;
    _history = _service.clear_expired_and_get_history();
    _adapter.notifyDataSetChanged();
    invalidate();
  }

  /** Show the text or the image of [clip] in a view of the
      [clipboard_history_entry] or [clipboard_pin_entry] layout. */
  static void bind_clip(View v, Clip clip, final BaseAdapter adapter)
  {
    TextView text = (TextView)v.findViewById(R.id.clipboard_entry_text);
    ImageView image = (ImageView)v.findViewById(R.id.clipboard_entry_image);
    if (!clip.is_image())
    {
      text.setVisibility(View.VISIBLE);
      image.setVisibility(View.GONE);
      image.setImageBitmap(null);
      text.setText(clip.text);
      return;
    }
    ClipboardHistoryService service =
      ClipboardHistoryService.get_service(v.getContext());
    Bitmap b = (service == null) ? null : service.thumbnail(clip,
        new Runnable() {
          public void run() { adapter.notifyDataSetChanged(); }
        });
    if (b == null)
    {
      text.setVisibility(View.VISIBLE);
      image.setVisibility(View.GONE);
      image.setImageBitmap(null);
      text.setText(R.string.clipboard_image);
    }
    else
    {
      text.setVisibility(View.GONE);
      image.setVisibility(View.VISIBLE);
      image.setImageBitmap(b);
    }
  }

  class ClipboardEntriesAdapter extends BaseAdapter
  {
    public ClipboardEntriesAdapter() {}

    @Override
    public int getCount() { return _history.size(); }
    @Override
    public Object getItem(int pos) { return _history.get(pos); }
    @Override
    public long getItemId(int pos) { return pos; }

    @Override
    public View getView(final int pos, View v, ViewGroup _parent)
    {
      if (v == null)
        v = View.inflate(getContext(), R.layout.clipboard_history_entry, null);
      bind_clip(v, _history.get(pos), this);
      v.findViewById(R.id.clipboard_entry_addpin).setOnClickListener(
          new View.OnClickListener()
          {
            @Override
            public void onClick(View v) { pin_entry(pos); }
          });
      v.findViewById(R.id.clipboard_entry_remove).setOnClickListener(
          new View.OnClickListener()
          {
            @Override
            public void onClick(View v) { remove_entry(pos); }
          });
      return v;
    }
  }
}
