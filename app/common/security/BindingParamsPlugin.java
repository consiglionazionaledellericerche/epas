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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import play.PlayPlugin;
import play.mvc.Scope;

/**
 * Toglie dai parametri delle richieste quelli che il binding di Play applicherebbe a campi
 * interni delle entità.
 *
 * <p>{@code JPABase.willBeSaved} è un campo pubblico: Play lo imposta come ogni altro campo
 * pubblico (es. con {@code user.willBeSaved=true}) e con il campo a true Hibernate salva alla
 * fine della richiesta le modifiche fatte dal binding all'entità, anche se l'azione non chiama
 * {@code save()} perché risponde con un errore (es. 403 dopo il controllo dei permessi).</p>
 *
 * <p>In conf/play.plugins deve avere priorità minore di 200: il ValidationPlugin di Play lega
 * gli argomenti dell'azione nel suo beforeActionInvocation.</p>
 */
@Slf4j
public class BindingParamsPlugin extends PlayPlugin {

  static final String WILL_BE_SAVED = "willBeSaved";
  private static final Pattern SEPARATORS = Pattern.compile("[.\\[\\]]+");

  @Override
  public void beforeActionInvocation(Method actionMethod) {
    final Scope.Params params = Scope.Params.current();
    if (params == null) {
      return;
    }
    List<String> removed = new ArrayList<>();
    for (String name : new ArrayList<>(params.all().keySet())) {
      if (isInternal(name)) {
        removed.add(name);
      }
    }
    for (String name : removed) {
      params.remove(name);
    }
    if (!removed.isEmpty()) {
      log.warn("Parametri interni ignorati nella richiesta a {}: {}", actionMethod, removed);
    }
  }

  /**
   * Indica se il parametro imposterebbe un campo interno delle entità.
   *
   * @param name il nome del parametro (es. user.willBeSaved o user[willBeSaved])
   * @return true se una parte del nome è willBeSaved
   */
  static boolean isInternal(String name) {
    if (name == null) {
      return false;
    }
    for (String part : SEPARATORS.split(name)) {
      if (WILL_BE_SAVED.equalsIgnoreCase(part.trim())) {
        return true;
      }
    }
    return false;
  }
}
