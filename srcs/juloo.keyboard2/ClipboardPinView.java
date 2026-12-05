package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import java.util.Collections;
import java.util.List;
import juloo.keyboard2.ClipboardHistoryService.Clip;

/** The pinned clips. They are stored by [ClipboardHistoryService]. */
public final class ClipboardPinView extends NonScrollListView
  implements ClipboardHistoryService.OnClipboardHistoryChange
{
  List<Clip> _entries;
  ClipboardHistoryService _service;
  ClipboardPinEntriesAdapter _adapter;

  public ClipboardPinView(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    _entries = Collections.emptyList();
    _service = ClipboardHistoryService.get_service(ctx);
    if (_service != null)
      _entries = _service.get_pinned();
    _adapter = this.new ClipboardPinEntriesAdapter();
    setAdapter(_adapter);
    setOnItemClickListener(new AdapterView.OnItemClickListener() {
      @Override
      public void onItemClick(AdapterView<?> _p, View _v, int pos, long _id)
      {
        paste_entry(pos);
      }
    });
  }

  /** Remove the entry at index [pos] and persist the change. */
  public void remove_entry(int pos)
  {
    if (pos < 0 || pos >= _entries.size())
      return;
    _service.unpin(_entries.get(pos));
  }

  /** Send the specified entry to the editor. */
  public void paste_entry(int pos)
  {
    ClipboardHistoryService.paste(_entries.get(pos));
  }

  @Override
  public void on_clipboard_history_change()
  {
    _entries = _service.get_pinned();
    _adapter.notifyDataSetChanged();
    invalidate();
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

  class ClipboardPinEntriesAdapter extends BaseAdapter
  {
    public ClipboardPinEntriesAdapter() {}

    @Override
    public int getCount() { return _entries.size(); }
    @Override
    public Object getItem(int pos) { return _entries.get(pos); }
    @Override
    public long getItemId(int pos) { return pos; }

    @Override
    public View getView(final int pos, View v, ViewGroup _parent)
    {
      if (v == null)
        v = View.inflate(getContext(), R.layout.clipboard_pin_entry, null);
      ClipboardHistoryView.bind_clip(v, _entries.get(pos), this);
      v.findViewById(R.id.clipboard_pin_remove).setOnClickListener(
          new View.OnClickListener()
          {
            @Override
            public void onClick(View v)
            {
              AlertDialog d = Utils.ime_dialog_builder(getContext())
                .setTitle(R.string.clipboard_remove_confirm)
                .setPositiveButton(R.string.clipboard_remove_confirmed,
                    new DialogInterface.OnClickListener(){
                      public void onClick(DialogInterface _dialog, int _which)
                      {
                        remove_entry(pos);
                      }
                    })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
              Utils.show_dialog_on_ime(d, v.getWindowToken());
            }
          });
      return v;
    }
  }
}
