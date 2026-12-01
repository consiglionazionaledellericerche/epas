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

package absences;

import com.google.common.base.Optional;
import com.google.inject.Inject;
import common.injection.StaticInject;
import db.h2support.H2Examples;
import java.lang.reflect.Field;
import java.util.List;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.Person;
import org.joda.time.LocalDate;
import org.junit.Test;
import play.cache.Cache;
import play.cache.EhCacheImpl;
import play.test.UnitTest;

/**
 * Svuotamento della cache dei riepiloghi ferie (issue #711).
 */
@StaticInject
public class VacationCacheTest extends UnitTest {

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static AbsenceService absenceService;

  private static final String[] TYPES = {"VACATION", "PERMISSION"};

  private static String key(Contract contract, int year, String type) {
    return contract.id + "-" + year + "-" + type;
  }

  private static void fill(Contract contract, int fromYear, int toYear) {
    for (int year = fromYear; year <= toYear; year++) {
      for (String type : TYPES) {
        Cache.set(key(contract, year, type), "cached");
      }
    }
  }

  /**
   * Le chiavi presenti nella cache EhCache di Play: una chiave impostata a null resta fra queste.
   */
  @SuppressWarnings("unchecked")
  private static List<Object> ehCacheKeys() throws Exception {
    Field field = EhCacheImpl.class.getDeclaredField("cache");
    field.setAccessible(true);
    net.sf.ehcache.Cache cache = (net.sf.ehcache.Cache) field.get(Cache.cacheImpl);
    return cache.getKeys();
  }

  @Test
  public void emptyFromPreviousYearOfModifiedDate() throws Exception {
    final int nextYear = LocalDate.now().getYear() + 1;
    Person person = h2Examples.normalEmployee(new LocalDate(2009, 2, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    fill(contract, 2008, nextYear);

    absenceService.emptyVacationCache(person, new LocalDate(2020, 5, 1));

    final List<Object> keys = ehCacheKeys();
    for (int year = 2008; year <= nextYear; year++) {
      for (String type : TYPES) {
        final String key = key(contract, year, type);
        if (year < 2019) {
          assertEquals("anno " + year + " non va svuotato", "cached", Cache.get(key));
        } else {
          assertNull("anno " + year + " va svuotato", Cache.get(key));
          assertFalse("la chiave " + key + " va cancellata, non impostata a null",
              keys.contains(key));
        }
      }
    }
  }

  @Test
  public void emptyWholeContract() throws Exception {
    final int nextYear = LocalDate.now().getYear() + 1;
    Person person = h2Examples.normalEmployee(new LocalDate(2009, 2, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    fill(contract, 2008, nextYear);

    absenceService.emptyVacationCache(contract);

    final List<Object> keys = ehCacheKeys();
    for (int year = 2008; year <= nextYear; year++) {
      for (String type : TYPES) {
        assertFalse("la chiave dell'anno " + year + " va cancellata",
            keys.contains(key(contract, year, type)));
      }
    }
  }

  @Test
  public void otherContractsUntouched() {
    Person person = h2Examples.normalEmployee(new LocalDate(2009, 2, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    Cache.set(key(contract, 2020, "VACATION"), "cached");

    // data fuori da ogni contratto della persona
    absenceService.emptyVacationCache(person, new LocalDate(2000, 1, 1));

    assertEquals("cached", Cache.get(key(contract, 2020, "VACATION")));
  }
}
