package juloo.keyboard2;

import org.junit.Test;
import static org.junit.Assert.*;

public class ClipboardHistoryServiceTest
{
  public ClipboardHistoryServiceTest() {}

  /** Only the images can be given to the editors, not the other files of the
      directory, like the history. */
  @Test
  public void imageNames() throws Exception
  {
    assertTrue(ClipboardHistoryService.is_image_name(
          "0123456789abcdef0123456789abcdef01234567.png"));
    assertTrue(ClipboardHistoryService.is_image_name(
          "0123456789abcdef0123456789abcdef01234567.img"));
    assertFalse(ClipboardHistoryService.is_image_name("history.json"));
    assertFalse(ClipboardHistoryService.is_image_name("history.json.tmp"));
    assertFalse(ClipboardHistoryService.is_image_name("copy.tmp"));
    assertFalse(ClipboardHistoryService.is_image_name(null));
    assertFalse(ClipboardHistoryService.is_image_name(
          "../0123456789abcdef0123456789abcdef01234567.png"));
    assertFalse(ClipboardHistoryService.is_image_name(
          "0123456789abcdef0123456789abcdef01234567.png/../history.json"));
  }
}
