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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import dao.CertificationDao;
import dao.CompetenceDao;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import manager.configurations.EpasParam.RecomputationType;
import models.Certification;
import models.Competence;
import models.Office;
import models.Person;
import org.joda.time.LocalDate;

/**
 * Allinea i dati già presenti alle afferenze di una persona, quando un trasferimento è registrato
 * o modificato con una data passata: competenze attribuite ad una sede a cui la persona non
 * afferiva in quel mese e giorni calcolati con i parametri dell'altra sede.
 */
@Slf4j
public class PersonOfficeDataManager {

  private final CompetenceDao competenceDao;
  private final CertificationDao certificationDao;
  private final PersonRecomputations personRecomputations;

  @Inject
  PersonOfficeDataManager(CompetenceDao competenceDao, CertificationDao certificationDao,
      PersonRecomputations personRecomputations) {
    this.competenceDao = competenceDao;
    this.certificationDao = certificationDao;
    this.personRecomputations = personRecomputations;
  }

  /**
   * Allinea le competenze della persona dal mese della data indicata e, se la data non è futura,
   * accoda il ricalcolo della sua situazione dopo il commit.
   *
   * @param person la persona, con le afferenze già aggiornate
   * @param from la prima data in cui è cambiata la sede
   * @return i messaggi sulle competenze spostate e su quanto va verificato a mano.
   */
  public List<String> officesChangedSince(Person person, LocalDate from) {
    // un solo messaggio per tipo di avviso, con l'elenco dei mesi
    final Map<String, Set<String>> messages = new LinkedHashMap<>();
    for (Competence competence : competenceDao.getCompetencesSince(person, from)) {
      alignCompetence(competence, from, messages);
    }
    for (Certification certification : certificationDao.personCertificationsSince(person, from)) {
      final List<Office> offices =
          monthOffices(person, certification.getYear(), certification.getMonth());
      if (!offices.isEmpty() && !offices.contains(certification.getSendingOffice())) {
        add(messages, String.format("Dati già inviati ad Attestati dalla sede %s, da correggere "
            + "su Attestati", certification.getSendingOffice().getName()),
            month(certification.getYear(), certification.getMonth()));
      }
    }
    if (!from.isAfter(LocalDate.now())) {
      personRecomputations.recomputePersons(person, ImmutableList.of(RecomputationType.DAYS),
          from);
    }
    final List<String> result = Lists.newArrayList();
    messages.forEach((text, months) -> result.add(text + ": " + String.join(", ", months)));
    result.forEach(m -> log.info("{}: {}", person.getFullname(), m));
    return result;
  }

  private static void add(Map<String, Set<String>> messages, String text, String month) {
    messages.computeIfAbsent(text, t -> new LinkedHashSet<>()).add(month);
  }

  /**
   * Una competenza di una sede a cui la persona non afferiva in quel mese non sarebbe gestita né
   * inviata da nessuno: passa alla sede del mese (l'ultima, se sono più di una).
   */
  private void alignCompetence(Competence competence, LocalDate from,
      Map<String, Set<String>> messages) {
    final Person person = competence.getPerson();
    final String month = month(competence.getYear(), competence.getMonth());
    final List<Office> offices =
        monthOffices(person, competence.getYear(), competence.getMonth());
    if (offices.isEmpty() || competence.getOffice() == null) {
      return;
    }
    if (offices.contains(competence.getOffice())) {
      if (offices.size() > 1 && competence.getYear() == from.getYear()
          && competence.getMonth() == from.getMonthOfYear()) {
        add(messages, String.format("Mese con più sedi, verificare le competenze già inserite "
            + "che restano alla sede %s", competence.getOffice().getName()), month);
      }
      return;
    }
    final Office source = competence.getOffice();
    final Office target = offices.get(offices.size() - 1);
    final Competence existing = competenceDao.getCompetences(
        com.google.common.base.Optional.of(person), competence.getYear(),
        com.google.common.base.Optional.of(competence.getMonth()),
        ImmutableList.of(competence.getCompetenceCode())).stream()
        .filter(c -> target.equals(c.getOffice())).findFirst().orElse(null);
    if (existing == null) {
      competence.setOffice(target);
      competence.save();
    } else {
      // una sola riga per sede: come nella migrazione i valori si sommano
      existing.setValueApproved(existing.getValueApproved() + competence.getValueApproved());
      if (competence.getExceededMins() != null) {
        existing.setExceededMins(competence.getExceededMins()
            + (existing.getExceededMins() == null ? 0 : existing.getExceededMins()));
      }
      existing.save();
      competence.delete();
    }
    add(messages, String.format("Competenza %s passata dalla sede %s alla sede %s%s",
        competence.getCompetenceCode().getCode(), source.getName(), target.getName(),
        existing != null ? " e sommata a quella già presente, da verificare"
            : offices.size() > 1 ? ", da verificare perché nel mese le sedi sono più di una"
                : ""), month);
  }

  private static List<Office> monthOffices(Person person, int year, int month) {
    final LocalDate begin = new LocalDate(year, month, 1);
    return person.getOfficesInPeriod(begin, begin.dayOfMonth().withMaximumValue());
  }

  private static String month(int year, int month) {
    return String.format("%02d/%d", month, year);
  }
}
