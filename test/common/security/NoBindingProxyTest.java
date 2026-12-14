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

import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.lang.reflect.Method;
import javax.inject.Inject;
import models.Person;
import models.User;
import org.hibernate.proxy.HibernateProxy;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * I campi di User, Person e BadgeReader che non si possono impostare dalle richieste non hanno
 * setter, nemmeno quando l'oggetto è un proxy Hibernate (che ridefinisce i setter senza le loro
 * annotazioni, per cui @NoBinding non basterebbe).
 */
@StaticInject
public class NoBindingProxyTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;

  @Test
  public void protectedSettersKeepNoBindingOnProxies() {
    Person person = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    JPA.em().flush();
    JPA.em().clear();
    User user = ((Person) Person.findById(person.id)).getUser();
    assertTrue("l'utente della persona dovrebbe essere un proxy", user instanceof HibernateProxy);
    // Play imposta solo le proprietà con un setter (BeanWrapper.registerSetters): i campi
    // protetti non devono averne, nemmeno sulla classe proxy
    for (String setter : new String[] {"setRoles", "setPasswordHash", "setPasswordSha512",
        "setRecoveryToken", "setExpireRecoveryToken", "setKeycloakId", "setPerson",
        "setBadgeReaders", "setUsersRolesOffices"}) {
      assertNull(setter, setter(user.getClass(), setter));
    }
    assertNull(setter(Person.class, "setUser"));
    assertNull(setter(models.BadgeReader.class, "setUser"));
  }

  private static Method setter(Class<?> clazz, String name) {
    for (Class<?> c = clazz; c != Object.class; c = c.getSuperclass()) {
      for (Method method : c.getDeclaredMethods()) {
        if (method.getName().equals(name) && method.getParameterTypes().length == 1) {
          return method;
        }
      }
    }
    return null;
  }
}
