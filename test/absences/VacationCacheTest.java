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
import java.util.ArrayList;
import java.util.List;
import manager.ContractManager;
import manager.services.absences.AbsenceService;
import models.Contract;
import models.Person;
import models.VacationPeriod;
import org.joda.time.LocalDate;
import org.junit.After;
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
  @Inject
  private static ContractManager contractManager;

  /**
   * Le chiavi scritte dal test, cancellate alla fine: contengono stringhe e non riepiloghi.
   */
  private final List<String> written = new ArrayList<>();

  private static String key(Contract contract, int year) {
    return AbsenceService.vacationCacheKey(contract, year);
  }

  private void put(String key) {
    written.add(key);
    Cache.set(key, "cached");
  }

  @After
  public void cleanCache() {
    written.forEach(Cache::delete);
    written.clear();
  }

  private void fill(Contract contract, int fromYear, int toYear) {
    for (int year = fromYear; year <= toYear; year++) {
      put(key(contract, year));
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
  public void emptyWholeContractOfModifiedDate() throws Exception {
    final int nextYear = LocalDate.now().getYear() + 1;
    Person person = h2Examples.normalEmployee(new LocalDate(2009, 2, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    fill(contract, 2009, nextYear);

    absenceService.emptyVacationCache(person, new LocalDate(2020, 5, 1));

    final List<Object> keys = ehCacheKeys();
    for (int year = 2009; year <= nextYear; year++) {
      final String key = key(contract, year);
      assertNull("anno " + year + " va svuotato", Cache.get(key));
      assertFalse("la chiave " + key + " va cancellata, non impostata a null",
          keys.contains(key));
    }
  }

  @Test
  public void emptyWholeContract() throws Exception {
    final int nextYear = LocalDate.now().getYear() + 1;
    Person person = h2Examples.normalEmployee(new LocalDate(2009, 2, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    fill(contract, 2009, nextYear);

    absenceService.emptyVacationCache(contract);

    final List<Object> keys = ehCacheKeys();
    for (int year = 2009; year <= nextYear; year++) {
      assertFalse("la chiave dell'anno " + year + " va cancellata",
          keys.contains(key(contract, year)));
    }
  }

  @Test
  public void otherContractsUntouched() {
    Person person = h2Examples.normalEmployee(new LocalDate(2009, 2, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    put(key(contract, 2020));

    // data fuori da ogni contratto della persona
    absenceService.emptyVacationCache(person, new LocalDate(2000, 1, 1));

    assertEquals("cached", Cache.get(key(contract, 2020)));
  }

  /**
   * Il piano ferie cambia i riepiloghi di tutti gli anni del periodo, anche quelli precedenti
   * l'inizializzazione da cui parte il ricalcolo.
   */
  @Test
  public void vacationPeriodChangeEmptiesYearsBeforeInitialization() {
    Person person = h2Examples.normalEmployee(new LocalDate(2019, 1, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    contract.setSourceDateResidual(new LocalDate(2024, 1, 1));
    contract.setSourceRemainingMinutesLastYear(0);
    contract.setSourceRemainingMinutesCurrentYear(0);
    contract.save();
    put(key(contract, 2021));

    VacationPeriod vp = new VacationPeriod();
    vp.setContract(contract);
    vp.setBeginDate(new LocalDate(2021, 1, 1));
    vp.setVacationCode(contract.getVacationPeriods().get(0).getVacationCode());
    assertTrue(contractManager.updateContractVacationPeriod(vp));

    assertNull(Cache.get(key(contract, 2021)));
  }

  /**
   * Il collegamento al contratto precedente svuota la cache anche quando il contratto precedente
   * non c'è (fixPreviousContract toglie un collegamento sbagliato e poi non trova il precedente).
   */
  @Test
  public void previousContractLinkWithoutPreviousEmptiesCache() {
    Person person = h2Examples.normalEmployee(new LocalDate(2019, 1, 1), Optional.absent());
    Contract contract = person.getContracts().get(0);
    put(key(contract, 2020));

    assertFalse(contractManager.applyPreviousContractLink(contract, true));

    assertNull(Cache.get(key(contract, 2020)));
  }

  /**
   * La cache di Play usa la configurazione di conf/ehcache.xml (50.000 elementi in memoria).
   */
  @Test
  public void ehCacheConfiguration() throws Exception {
    Field field = EhCacheImpl.class.getDeclaredField("cache");
    field.setAccessible(true);
    net.sf.ehcache.Cache cache = (net.sf.ehcache.Cache) field.get(Cache.cacheImpl);
    assertEquals(50000, cache.getCacheConfiguration().getMaxEntriesLocalHeap());
  }
}
