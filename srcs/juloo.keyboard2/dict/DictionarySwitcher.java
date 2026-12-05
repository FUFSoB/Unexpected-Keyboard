package juloo.keyboard2.dict;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.inputmethodservice.InputMethodService;
import java.util.ArrayList;
import java.util.List;
import juloo.keyboard2.*;

public final class DictionarySwitcher
{
  InputMethodService _ims;
  Dictionaries _dicts;
  SupportedDictionaries _sd;
  Callback _callback;

  public DictionarySwitcher(InputMethodService ims, Dictionaries dicts,
      Callback callback)
  {
    _ims = ims;
    _dicts = dicts;
    _sd = SupportedDictionaries.get(ims.getResources());
    _callback = callback;
  }

  /** Japanese is typed on its own layouts rather than with a dictionary. It is
      listed with the dictionaries and choosing it switches to a Japanese
      layout. Written in Japanese like the names of the dictionaries. */
  public static final String JAPANESE_NAME = "日本語";

  public void choose()
  {
    final List<String> dict_names = new ArrayList<String>(_dicts.get_installed());
    List<String> labels = new ArrayList<String>();
    for (String name : dict_names)
      labels.add(_sd.get_display_name(name));
    final boolean japanese = _callback.has_japanese_layout();
    if (japanese)
      labels.add(JAPANESE_NAME);
    int checked;
    if (_callback.is_japanese_layout())
      checked = japanese ? labels.size() - 1 : -1;
    else
      checked = dict_names.indexOf(
          Config.globalConfig().current_dictionary_name);
    AlertDialog dialog = Utils.ime_dialog_builder(_ims)
      .setTitle(R.string.dictionary_switcher_title)
      .setSingleChoiceItems(labels.toArray(new String[0]), checked,
        new DialogInterface.OnClickListener(){
          public void onClick(DialogInterface d, int which)
          {
            d.dismiss();
            if (which < dict_names.size())
              _callback.on_change_dictionary(dict_names.get(which));
            else
              _callback.switch_to_japanese();
          }
        })
      .setPositiveButton(R.string.launcher_button_dictionaries,
        new DialogInterface.OnClickListener(){
          public void onClick(DialogInterface _d, int _which)
          {
            _callback.launch_dictionaries_activity();
          }
        })
      .setNegativeButton(android.R.string.cancel, null)
      .create();
    Utils.show_dialog_on_ime(dialog, _ims);
  }

  public interface Callback
  {
    /** Called when the user switches dictionary. */
    public void on_change_dictionary(String dict_name);
    /** Open the dictionaries activity */
    public void launch_dictionaries_activity();
    /** Whether one of the layouts is Japanese. */
    public boolean has_japanese_layout();
    /** Whether the current layout is Japanese. */
    public boolean is_japanese_layout();
    /** Switch to the Japanese layout used most recently. */
    public void switch_to_japanese();
  }
}
