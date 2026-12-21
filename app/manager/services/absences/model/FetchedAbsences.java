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

package manager.services.absences.model;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import dao.absences.AbsenceComponentDao;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import models.Person;
import models.absences.Absence;
import models.absences.AbsenceType;
import org.joda.time.LocalDate;

/**
 * Le assenze lette per costruire le catene di una sola simulazione di inserimento: le catene
 * dei giorni di uno stesso intervallo coprono lo stesso arco di tempo e rileggerebbero le
 * stesse assenze (#712). Gli inserimenti simulati non sono persistiti e sono gestiti a parte
 * (previousInserts), quindi le assenze lette restano valide per tutta la simulazione. Va usata
 * solo all'interno di una simulazione, mai fra richieste diverse.
 */
public class FetchedAbsences {

  private final Map<List<Object>, List<Absence>> fetched = Maps.newHashMap();

  /**
   * Le assenze della persona nell'intervallo con quei codici, come
   * {@link AbsenceComponentDao#orderedAbsences(Person, LocalDate, LocalDate, Set)}, lette una
   * sola volta per ogni intervallo e insieme di codici.
   *
   * @param dao il dao delle assenze
   * @param person persona
   * @param begin inizio, può essere null
   * @param end fine, può essere null
   * @param codeSet i codici, se vuoto tutti
   * @return una nuova lista con le assenze ordinate
   */
  public List<Absence> orderedAbsences(AbsenceComponentDao dao, Person person, LocalDate begin,
      LocalDate end, Set<AbsenceType> codeSet) {
    final Set<Long> codeIds = codeSet.stream().map(code -> code.id).collect(Collectors.toSet());
    final List<Object> key = Arrays.asList(person.id, begin, end, codeIds);
    final List<Absence> absences = fetched.computeIfAbsent(key,
        k -> dao.orderedAbsences(person, begin, end, codeSet));
    return Lists.newArrayList(absences);
  }
}
