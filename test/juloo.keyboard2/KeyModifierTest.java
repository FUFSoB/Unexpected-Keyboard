package juloo.keyboard2;

import juloo.keyboard2.KeyModifier;
import juloo.keyboard2.KeyValue;
import org.junit.Test;
import static juloo.keyboard2.TestUtils.*;
import static org.junit.Assert.*;

public class KeyModifierTest
{
  public KeyModifierTest() {}

  @Test
  public void compose() throws Exception
  {
    assertEquals(eval("compose", "space", "space"), key("nbsp"));
    assertEquals(eval("compose", "-", "space"), str("~"));
    assertEquals(eval("compose", "space", "-"), str("~"));
  }

  @Test
  public void caps_lock() throws Exception
  {
    assertEquals(eval("capslock", "a"), key("A"));
    assertEquals(eval("capslock", "1"), key("1"));
    // Shift types letters in lower case, symbols as usual.
    assertEquals(eval("capslock", "shift", "a"), key("a"));
    assertEquals(eval("shift", "capslock", "a"), key("a"));
    assertEquals(eval("capslock", "shift", "1"), eval("shift", "1"));
    // Shortcuts are not affected.
    assertEquals(eval("capslock", "ctrl", "a"), eval("ctrl", "a"));
  }

  @Test
  public void caps_held() throws Exception
  {
    // Caps held, even while locked, is a system modifier like Ctrl.
    KeyValue[] held = { KeyValue.CAPS_HOLD };
    KeyValue[] locked_held = { key("capslock"), KeyValue.CAPS_HOLD };
    assertEquals(KeyModifier.modify(key("a"), Pointers.Modifiers.ofArray(held, 1)),
        eval("ctrl", "a"));
    assertEquals(KeyModifier.modify(key("a"),
          Pointers.Modifiers.ofArray(locked_held, 2)),
        eval("ctrl", "a"));
    assertEquals(Pointers.Modifiers.ofArray(locked_held, 2)
        .without(KeyValue.Modifier.CAPS_HOLD).size(), 1);
  }
}
