/*
 * Copyright (C) 2026  Consiglio Nazionale delle Ricerche
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU Affero General Public License as
 *     published by the Free Software Foundation, either version 3 of the
 *     License, or (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU Affero General Public License for more details.
 *
 *     You should have received a copy of the GNU Affero General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package helpers;

import com.google.common.collect.Lists;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Gli avvisi del flash restano entro la dimensione di un cookie.
 */
public class FlashMessagesTest extends UnitTest {

  @Test
  public void fewMessagesAreAllShown() {
    assertEquals("a. b", FlashMessages.join(Lists.newArrayList("a", "b")));
    assertEquals("", FlashMessages.join(Lists.newArrayList()));
  }

  @Test
  public void excessMessagesAreCounted() {
    final List<String> messages = Collections.nCopies(100,
        String.join("", Collections.nCopies(10, "avviso ")));
    final String text = FlashMessages.join(messages);
    assertTrue(text.length() < 1700);
    assertTrue(text, text.matches("(?s).*Altri \\d+ avvisi sono nel log dell'applicazione"));
  }
}
