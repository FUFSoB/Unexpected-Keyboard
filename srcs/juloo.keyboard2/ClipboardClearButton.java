package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.util.AttributeSet;
import android.view.View;

/** Clears the clipboard history, after a confirmation. */
final class ClipboardClearButton extends View
  implements View.OnClickListener
{
  public ClipboardClearButton(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    setOnClickListener(this);
  }

  @Override
  public void onClick(View v)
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
}
