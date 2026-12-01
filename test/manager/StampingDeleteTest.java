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

package manager;

import com.google.common.collect.Lists;
import com.google.inject.Inject;
import common.injection.StaticInject;
import dao.PersonDayDao;
import db.h2support.H2Examples;
import models.Person;
import models.PersonDay;
import models.Stamping;
import models.Stamping.WayType;
import org.joda.time.LocalDate;
import org.joda.time.LocalDateTime;
import org.junit.Test;
import play.db.jpa.JPA;
import play.test.UnitTest;

/**
 * Cancellazione di una timbratura seguita dal ricalcolo del giorno (#669): se la collezione
 * delle timbrature del giorno è già caricata nella sessione, la timbratura cancellata non deve
 * restarvi, altrimenti il salvataggio del giorno durante il ricalcolo fallisce.
 */
@StaticInject
public class StampingDeleteTest extends UnitTest {

  private static final LocalDate DAY = new LocalDate(2026, 10, 14);

  @Inject
  private static H2Examples h2Examples;
  @Inject
  private static PersonDayDao personDayDao;
  @Inject
  private static PersonDayManager personDayManager;
  @Inject
  private static ConsistencyManager consistencyManager;
  @Inject
  private static StampingManager stampingManager;

  @Test
  public void deleteWithStampingsLoaded() {
    PersonDay pd = dayWithStampings(WayType.in, WayType.out, WayType.in, WayType.out);
    assertEquals(4, pd.getStampings().size());

    stampingManager.deleteStamping(pd.getStampings().get(3));
    assertEquals(3, pd.getStampings().size());
    consistencyManager.updatePersonSituation(pd.getPerson().id, DAY);

    assertDay(pd.id, 3, 180);
  }

  @Test
  public void deleteWithStampingsNotLoaded() {
    PersonDay pd = dayWithStampings(WayType.in, WayType.out, WayType.in, WayType.out);
    Long stampingId = (Long) JPA.em()
        .createQuery("select max(s.id) from Stamping s where s.personDay.id = :id")
        .setParameter("id", pd.id).getSingleResult();
    JPA.em().clear();

    Stamping stamping = Stamping.findById(stampingId);
    stampingManager.deleteStamping(stamping);
    consistencyManager.updatePersonSituation(stamping.getPersonDay().getPerson().id, DAY);

    assertDay(pd.id, 3, 180);
  }

  /**
   * Come la rimozione delle timbrature disaccoppiate in Administration: più timbrature
   * cancellate nello stesso giorno scorrendone le timbrature, poi il ricalcolo.
   */
  @Test
  public void deleteUncoupledStampingsThenRecompute() {
    PersonDay pd = dayWithStampings(WayType.in, WayType.out, WayType.out, WayType.out);
    personDayManager.setValidPairStampings(pd.getStampings());

    int deleted = 0;
    for (Stamping stamping : Lists.newArrayList(pd.getStampings())) {
      if (!stamping.valid) {
        stampingManager.deleteStamping(stamping);
        deleted++;
      }
    }
    assertEquals(2, deleted);
    consistencyManager.updatePersonSituation(pd.getPerson().id, DAY);

    assertDay(pd.id, 2, 180);
  }

  /**
   * Giorno con timbrature alle 9, 12, 13 e 15 nei versi indicati, ricaricato in una sessione
   * pulita.
   */
  private PersonDay dayWithStampings(WayType... ways) {
    JPA.em().clear();
    Person person = h2Examples.activeNormalEmployee(new LocalDate(2026, 1, 1));
    PersonDay pd = personDayManager.getOrCreateAndPersistPersonDay(person, DAY);
    int[] hours = {9, 12, 13, 15};
    for (int i = 0; i < ways.length; i++) {
      Stamping stamping = new Stamping(pd, new LocalDateTime(2026, 10, 14, hours[i], 0));
      stamping.setWay(ways[i]);
      stamping.save();
    }
    pd.save();
    JPA.em().flush();
    JPA.em().clear();
    return personDayDao.getPersonDayById(pd.id);
  }

  private static void assertDay(long personDayId, int stampings, int timeAtWork) {
    JPA.em().flush();
    JPA.em().clear();
    PersonDay pd = personDayDao.getPersonDayById(personDayId);
    assertEquals(stampings, pd.getStampings().size());
    assertEquals(timeAtWork, pd.getTimeAtWork().intValue());
  }
}
