package juloo.keyboard2;

import org.junit.Test;
import static org.junit.Assert.*;

public class EditorConfigTest
{
  public EditorConfigTest() {}

  @Test
  public void is_telegram()
  {
    assertTrue(EditorConfig.is_telegram("org.telegram.messenger"));
    assertTrue(EditorConfig.is_telegram("org.telegram.messenger.web"));
    assertFalse(EditorConfig.is_telegram("org.thunderdog.challegram"));
    assertFalse(EditorConfig.is_telegram("com.example"));
    assertFalse(EditorConfig.is_telegram(null));
  }
}
