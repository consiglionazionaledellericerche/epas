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

import com.google.common.util.concurrent.RateLimiter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import play.PlayPlugin;
import play.mvc.Http;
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
 *
 * <p>Il corpo della richiesta viene letto solo se contiene parametri di form: altrimenti (es.
 * JSON) resta disponibile all'azione, e si controllano solo i parametri già decodificati da
 * Play (query string e route).</p>
 */
@Slf4j
public class BindingParamsPlugin extends PlayPlugin {

  static final String WILL_BE_SAVED = "willBeSaved";
  @SuppressWarnings("UnstableApiUsage")
  private static final RateLimiter LOG_LIMITER = RateLimiter.create(1.0);
  private static final Pattern SEPARATORS = Pattern.compile("[.\\[\\]]+");

  @Override
  public void beforeActionInvocation(Method actionMethod) {
    final Scope.Params params = Scope.Params.current();
    final Http.Request request = Http.Request.current();
    if (params == null || request == null) {
      return;
    }
    // Per le richieste senza form bastano i parametri già decodificati da Play (query string e
    // route): params.all() leggerebbe il corpo, che deve restare disponibile all'azione.
    // le azioni senza argomenti non legano nulla dal corpo (gli intercettori @Before non hanno
    // argomenti): il corpo resta all'azione, es. i report CSP
    final boolean formBody = hasFormBody(request.contentType)
        && actionMethod.getParameterCount() > 0;
    final Collection<String> names = formBody ? params.all().keySet() : params.data.keySet();
    List<String> removed = new ArrayList<>();
    for (String name : names) {
      if (isInternal(name)) {
        removed.add(name);
      }
    }
    for (String name : removed) {
      if (formBody) {
        params.remove(name);
      } else {
        // params.remove leggerebbe il corpo; l'albero dei parametri non è ancora generato
        params.data.remove(name);
      }
    }
    // al più una riga al secondo: le richieste possono essere anonime
    if (!removed.isEmpty() && LOG_LIMITER.tryAcquire()) {
      log.warn("Ignorati {} parametri interni nella richiesta a {}.{}", removed.size(),
          actionMethod.getDeclaringClass().getSimpleName(), actionMethod.getName());
    }
  }

  /**
   * Indica se Play ricava parametri dal corpo di una richiesta con questo content type.
   *
   * @param contentType il content type della richiesta
   * @return true per le form urlencoded e multipart
   */
  static boolean hasFormBody(String contentType) {
    if (contentType == null) {
      return false;
    }
    final String type = contentType.toLowerCase(Locale.ROOT);
    return type.startsWith("application/x-www-form-urlencoded")
        || type.startsWith("multipart/");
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
