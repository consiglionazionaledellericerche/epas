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

import com.google.common.base.Verify;
import com.google.common.collect.Lists;
import dao.PersonOfficeDao;
import dao.RoleDao;
import dao.UsersRolesOfficesDao;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.inject.Inject;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import models.Office;
import models.Person;
import models.PersonOffice;
import models.Role;
import models.UsersRolesOffices;
import org.joda.time.LocalDate;

/**
 * Gestione delle afferenze periodicizzate delle persone alle sedi.
 * Tutti i cambi di sede (interfaccia di amministrazione, trasferimento massivo, sincronizzazione
 * con sistemi esterni) devono passare da questo manager.
 */
@Slf4j
public class PersonOfficeManager {

  private final UsersRolesOfficesDao uroDao;
  private final RoleDao roleDao;
  private final OfficeManager officeManager;
  private final RegistryNotificationManager registryNotificationManager;
  private final PersonOfficeDao personOfficeDao;
  private final PersonOfficeServicesManager servicesManager;
  private final PersonOfficeDataManager dataManager;

  /**
   * Default constructor.
   */
  @Inject
  public PersonOfficeManager(UsersRolesOfficesDao uroDao, RoleDao roleDao,
      OfficeManager officeManager, RegistryNotificationManager registryNotificationManager,
      PersonOfficeDao personOfficeDao, PersonOfficeServicesManager servicesManager,
      PersonOfficeDataManager dataManager) {
    this.uroDao = uroDao;
    this.roleDao = roleDao;
    this.officeManager = officeManager;
    this.registryNotificationManager = registryNotificationManager;
    this.personOfficeDao = personOfficeDao;
    this.servicesManager = servicesManager;
    this.dataManager = dataManager;
  }

  /**
   * Trasferisce la persona nella sede indicata a partire dalla data specificata, chiudendo
   * l'afferenza in corso il giorno precedente. Se il trasferimento è già efficace allinea il
   * ruolo di dipendente alla nuova sede e notifica il cambio di sede. Se la data è passata allinea
   * anche competenze e giorni già calcolati (vedi {@link PersonOfficeDataManager}).
   *
   * @param person la persona da trasferire
   * @param office la sede di destinazione
   * @param date la data di decorrenza
   * @return l'afferenza verso la sede di destinazione e i messaggi sui servizi di reperibilità
   *     e turno della sede di provenienza terminati per effetto del trasferimento.
   */
  public TransferResult changeOffice(Person person, Office office, LocalDate date) {
    Verify.verifyNotNull(person);
    Verify.verifyNotNull(office);
    Verify.verifyNotNull(date);

    final Office oldOffice = person.getOffice();
    final Office leavingOffice = person.getOfficeAt(date.minusDays(1));
    final boolean alreadyInOffice = office.equals(person.getOfficeAt(date));
    final PersonOffice personOffice = person.changeOffice(office, date);
    if (personOffice.getBeginDate().equals(date)) {
      personOffice.setApplied(!date.isAfter(LocalDate.now()));
    }
    person.getPersonOffices().forEach(PersonOffice::save);
    log.info("Afferenza di {} alla sede {} dal {}", person.getFullname(), office.getName(), date);

    // La presenza nei servizi di reperibilità e turno della sede lasciata termina il giorno
    // precedente il trasferimento
    final boolean leaves = leavingOffice != null && !leavingOffice.equals(office);
    // se il periodo inserito è seguito da un ritorno alla stessa sede i servizi continuano
    final boolean comesBack = leaves && person.getPersonOfficesInPeriod(date, null).stream()
        .anyMatch(po -> po.getOffice().equals(leavingOffice));
    final List<String> messages = Lists.newArrayList();
    if (leaves && !comesBack) {
      messages.addAll(servicesManager.endServicesInOffice(person, leavingOffice, date));
    } else if (comesBack) {
      messages.add(String.format("La persona torna poi alla sede %s: verificare servizi di "
          + "reperibilità, turni e gruppi del periodo. %s", leavingOffice.getName(),
          date.isAfter(LocalDate.now()) ? "I ruoli su quella sede saranno rimossi alla decorrenza"
              : "I ruoli su quella sede restano attivi: rimuoverli se non servono"));
      messages.forEach(m -> log.info("{}: {}", person.getFullname(), m));
    }
    if (!alreadyInOffice) {
      messages.addAll(dataManager.officesChangedSince(person, date));
    }

    if (!date.isAfter(LocalDate.now())) {
      if (leaves && !comesBack) {
        messages.addAll(servicesManager.removeRolesInOffice(person, leavingOffice));
      }
      alignEmployeeRole(person);
      if (oldOffice != null && !oldOffice.equals(person.getOffice())) {
        registryNotificationManager.notifyPersonHasChangedOffice(person, oldOffice);
      }
    }
    return new TransferResult(personOffice, messages);
  }

  /**
   * Esito di un trasferimento di sede.
   */
  @Value
  public static class TransferResult {
    PersonOffice personOffice;
    /** Le operazioni effettuate sui servizi di reperibilità e turno della sede lasciata. */
    List<String> messages;
  }

  /**
   * Modifica sede e date di un'afferenza esistente.
   *
   * @param messages vi aggiunge i messaggi sui dati allineati (vedi
   *     {@link PersonOfficeDataManager})
   * @return la lista degli errori di validazione, vuota se la modifica è stata salvata.
   */
  public List<String> update(PersonOffice personOffice, Office office, LocalDate beginDate,
      LocalDate endDate, List<String> messages) {
    final Person person = personOffice.getPerson();
    final Office oldOffice = person.getOffice();
    final LocalDate changedFrom =
        firstChange(personOffice, office, beginDate, endDate);
    personOffice.setOffice(office);
    personOffice.setBeginDate(beginDate);
    personOffice.setEndDate(endDate);
    final List<String> errors = validate(person);
    if (!errors.isEmpty()) {
      personOffice.refresh();
      return errors;
    }
    // un trasferimento non ancora applicato che ora risulta iniziato è applicato subito
    final boolean started = !beginDate.isAfter(LocalDate.now());
    final Office leftOffice = started && !personOffice.isApplied()
        ? person.getOfficeAt(beginDate.minusDays(1)) : null;
    final boolean left = leftOffice != null && !leftOffice.equals(person.getOffice());
    personOffice.setApplied(started);
    personOffice.save();
    if (left) {
      messages.addAll(servicesManager.removeRolesInOffice(person, leftOffice));
    }
    if (changedFrom != null) {
      messages.addAll(dataManager.officesChangedSince(person, changedFrom));
    }
    alignEmployeeRole(person);
    if (left) {
      registryNotificationManager.notifyPersonHasChangedOffice(person, leftOffice);
    } else if (oldOffice != null && !oldOffice.equals(person.getOffice())) {
      registryNotificationManager.notifyPersonHasChangedOffice(person, oldOffice);
    }
    return errors;
  }

  /**
   * Il primo giorno in cui la modifica dell'afferenza cambia la sede della persona, null se non
   * cambia niente.
   */
  private static LocalDate firstChange(PersonOffice personOffice, Office office,
      LocalDate beginDate, LocalDate endDate) {
    final LocalDate oldBegin = personOffice.getBeginDate();
    final LocalDate oldEnd = personOffice.getEndDate();
    if (!office.equals(personOffice.getOffice()) || !beginDate.equals(oldBegin)) {
      return beginDate.isBefore(oldBegin) ? beginDate : oldBegin;
    }
    if (Objects.equals(endDate, oldEnd)) {
      return null;
    }
    final LocalDate firstEnd = oldEnd == null || endDate != null && endDate.isBefore(oldEnd)
        ? endDate : oldEnd;
    return firstEnd.plusDays(1);
  }

  /**
   * Elimina un'afferenza. Non è possibile eliminare l'unica afferenza della persona.
   *
   * @return la lista degli errori, vuota se l'afferenza è stata eliminata.
   */
  public List<String> delete(PersonOffice personOffice) {
    final Person person = personOffice.getPerson();
    if (person.getPersonOffices().size() <= 1) {
      return Lists.newArrayList("Non è possibile eliminare l'unica afferenza della persona");
    }
    person.getPersonOffices().remove(personOffice);
    personOffice.delete();
    alignEmployeeRole(person);
    return Lists.newArrayList();
  }

  /**
   * Verifica che le afferenze della persona abbiano date coerenti e non si sovrappongano.
   *
   * @return la lista degli errori riscontrati.
   */
  public List<String> validate(Person person) {
    final List<String> errors = Lists.newArrayList();
    final List<PersonOffice> sorted = person.getPersonOffices().stream()
        .sorted(Comparator.comparing(PersonOffice::getBeginDate))
        .collect(Collectors.toList());
    PersonOffice previous = null;
    for (PersonOffice po : sorted) {
      if (po.getEndDate() != null && po.getEndDate().isBefore(po.getBeginDate())) {
        errors.add(String.format("L'afferenza a %s termina prima di iniziare",
            po.getOffice().getName()));
      }
      if (previous != null
          && (previous.getEndDate() == null || !previous.getEndDate().isBefore(po.getBeginDate()))) {
        errors.add(String.format("L'afferenza a %s si sovrappone a quella a %s",
            po.getOffice().getName(), previous.getOffice().getName()));
      }
      previous = po;
    }
    return errors;
  }

  /**
   * Allinea il ruolo di dipendente della persona alla sede di afferenza corrente.
   */
  public void alignEmployeeRole(Person person) {
    final Office current = person.getOffice();
    if (current == null || person.getUser() == null) {
      return;
    }
    final List<UsersRolesOffices> uroList = uroDao.getUsersRolesOfficesByUser(person.getUser());
    for (UsersRolesOffices uro : uroList) {
      if (uro.getRole().getName().equals(Role.EMPLOYEE) && !uro.getOffice().equals(current)) {
        uro.delete();
      }
    }
    officeManager.setUro(person.getUser(), current, roleDao.getRoleByName(Role.EMPLOYEE));
  }

  /**
   * Rende efficaci i trasferimenti inseriti con data futura e ormai iniziati, compresi quelli dei
   * giorni in cui il server era spento: rimuove i ruoli sulla sede lasciata, allinea il ruolo di
   * dipendente e notifica il cambio di sede.
   *
   * @return il numero di trasferimenti applicati.
   */
  public int applyStartedTransfers() {
    final List<PersonOffice> pending = personOfficeDao.notAppliedStartedBy(LocalDate.now());
    for (PersonOffice po : pending) {
      final Person person = po.getPerson();
      final Office current = person.getOffice();
      final Office oldOffice = person.getOfficeAt(po.getBeginDate().minusDays(1));
      // con più trasferimenti in sospeso la persona può essere già tornata nella sede lasciata
      final boolean left = oldOffice != null && !oldOffice.equals(po.getOffice())
          && !oldOffice.equals(current);
      if (left) {
        servicesManager.removeRolesInOffice(person, oldOffice);
      }
      alignEmployeeRole(person);
      if (left && current != null) {
        registryNotificationManager.notifyPersonHasChangedOffice(person, oldOffice);
      }
      po.setApplied(true);
      po.save();
    }
    return pending.size();
  }
}
