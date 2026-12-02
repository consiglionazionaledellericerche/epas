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

package common.security;

import java.util.List;
import org.junit.Test;
import play.Play;
import play.PlayPlugin;
import play.data.validation.ValidationPlugin;
import play.test.UnitTest;

/**
 * Parametri interni tolti dalle richieste prima del binding.
 */
public class BindingParamsPluginTest extends UnitTest {

  @Test
  public void recognizesInternalParams() {
    assertTrue(BindingParamsPlugin.isInternal("willBeSaved"));
    assertTrue(BindingParamsPlugin.isInternal("user.willBeSaved"));
    assertTrue(BindingParamsPlugin.isInternal("person.user.willBeSaved"));
    assertTrue(BindingParamsPlugin.isInternal("user[willBeSaved]"));
    assertTrue(BindingParamsPlugin.isInternal("items[0].WILLBESAVED"));
    assertFalse(BindingParamsPlugin.isInternal("user.username"));
    assertFalse(BindingParamsPlugin.isInternal("willBeSavedNote"));
    assertFalse(BindingParamsPlugin.isInternal(null));
  }

  @Test
  public void readsOnlyFormBodies() {
    assertTrue(BindingParamsPlugin.hasFormBody("application/x-www-form-urlencoded"));
    assertTrue(BindingParamsPlugin.hasFormBody("multipart/form-data; boundary=x"));
    assertFalse(BindingParamsPlugin.hasFormBody("application/json"));
    assertFalse(BindingParamsPlugin.hasFormBody("text/html"));
    assertFalse(BindingParamsPlugin.hasFormBody(null));
  }

  @Test
  public void looksForInternalParamsInQueryString() {
    assertTrue(BindingParamsPlugin.mentionsInternalParam("user.willBeSaved=true"));
    assertTrue(BindingParamsPlugin.mentionsInternalParam("user%2EwillBe%53aved=true"));
    assertTrue(BindingParamsPlugin.mentionsInternalParam("a=%ZZ&user[WILLBESAVED]=1"));
    assertFalse(BindingParamsPlugin.mentionsInternalParam("id=3"));
    assertFalse(BindingParamsPlugin.mentionsInternalParam(null));
  }

  /**
   * Il plugin deve togliere i parametri prima che il ValidationPlugin leghi gli argomenti
   * dell'azione.
   */
  @Test
  public void runsBeforeValidationPlugin() {
    final List<PlayPlugin> plugins = Play.pluginCollection.getEnabledPlugins();
    final BindingParamsPlugin binding =
        Play.pluginCollection.getPluginInstance(BindingParamsPlugin.class);
    final ValidationPlugin validation =
        Play.pluginCollection.getPluginInstance(ValidationPlugin.class);
    assertNotNull("BindingParamsPlugin non registrato in conf/play.plugins", binding);
    assertTrue(plugins.contains(binding));
    assertTrue(binding.index < validation.index);
    assertTrue(plugins.indexOf(binding) < plugins.indexOf(validation));
  }
}
