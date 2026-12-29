/*
 * Copyright (C) 2021  Consiglio Nazionale delle Ricerche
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

package controllers;

import com.google.common.base.Optional;
import com.google.common.collect.FluentIterable;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.gdata.util.common.base.Preconditions;
import com.querydsl.core.QueryResults;
import common.security.PostOnly;
import common.security.SecurityRules;
import dao.OfficeDao;
import dao.PersonDao;
import dao.RoleDao;
import dao.UsersRolesOfficesDao;
import dao.wrapper.IWrapperFactory;
import dao.wrapper.IWrapperOffice;
import dao.wrapper.IWrapperPerson;
import dao.wrapper.function.WrapperModelFunctionFactory;
import helpers.FlashMessages;
import helpers.Web;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import manager.OfficeManager;
import manager.PersonOfficeManager;
import manager.PeriodManager;
import manager.configurations.ConfigurationManager;
import models.Institute;
import models.Office;
import models.Person;
import models.Role;
import models.UsersRolesOffices;
import org.joda.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.data.validation.Valid;
import play.data.validation.Validation;
import play.mvc.Controller;
import play.mvc.With;

/**
 * Controller per la gestione degli uffici.
 */
@With({Resecure.class})
public class Offices extends Controller {

  private static final Logger log = LoggerFactory.getLogger(Offices.class);
  @Inject
  static OfficeDao officeDao;
  @Inject
  static ConfigurationManager configurationManager;
  @Inject
  static IWrapperFactory wrapperFactory;
  @Inject
  static RoleDao roleDao;
  @Inject
  static SecurityRules rules;
  @Inject
  static PeriodManager periodManager;
  @Inject
  static PersonDao personDao;
  @Inject
  static PersonOfficeManager personOfficeManager;
  @Inject
  static UsersRolesOfficesDao uroDao;
  @Inject
  static OfficeManager officeManager;
  @Inject
  static WrapperModelFunctionFactory wrapperFunctionFactory;

  public static void index() {
    flash.keep();
    list(null);
  }

  /**
   * il metodo che gestisce la lista degli istituti.
   *
   * @param name l'eventuale parametro su cui filtrare gli istituti
   */
  public static void list(String name) {

    //la lista di institutes su cui si ha technical admin in almeno un office

    QueryResults<?> results = officeDao.institutes(
        Optional.<String>fromNullable(name), Optional.absent(), Optional.absent(),
        Security.getUser().get(), roleDao.getRoleByName(Role.TECHNICAL_ADMIN))
        .listResults();

    render(results, name);
  }

  /**
   * metodo che gestisce la visualizzazione dei dati di un istituto.
   *
   * @param id dell'istituto da visualizzare
   */
  public static void show(Long id) {
    final Office office = Office.findById(id);
    notFoundIfNull(office);
    render(office);
  }

  /**
   * metodo che gestisce la modifica di un office.
   *
   * @param id dell'istituto da modificare
   */
  public static void edit(Long id) {

    final Office office = Office.findById(id);
    notFoundIfNull(office);
    rules.checkIfPermitted(office);
    IWrapperOffice wrOffice = wrapperFactory.create(office);

    render(office, wrOffice);
  }

  /**
   * metodo che visualizza le informazioni di un istituto.
   *
   * @param instituteId id dell'istituto da visualizzare
   */
  public static void blank(Long instituteId) {
    final Institute institute = Institute.findById(instituteId);
    notFoundIfNull(institute);

    Office office = new Office();
    office.setInstitute(institute);
    render(office);
  }

  /**
   * metodo che salva le informazioni per un office.
   *
   * @param office la sede da salvare
   */
  @PostOnly
  public static void save(@Valid Office office) {

    Preconditions.checkNotNull(office.getInstitute());

    if (Validation.hasErrors()) {
      response.status = 400;
      log.warn("validation errors for {}: {}", office,
          validation.errorsMap());
      IWrapperOffice wrOffice = wrapperFactory.create(office);
      if (!office.isPersistent()) {
        render("@blank", office, wrOffice);
      } else {
        render("@edit", office, wrOffice);
      }
    } else {
      if (office.getBeginDate() == null) {
        office.setBeginDate(new LocalDate(LocalDate.now().getYear() - 1, 12, 31));
      }

      office.setCode(Optional.fromNullable(office.getCode()).orNull());
      office.save();

      // Configurazione iniziale di default ...
      configurationManager.updateConfigurations(office);

      periodManager.updatePropertiesInPeriodOwner(office);
      flash.success(Web.msgSaved(Office.class));
      Institutes.index();
    }
  }

  /**
   * metodo che cancella una sede.
   *
   * @param id della sede da cancellare
   */
  @PostOnly
  public static void delete(Long id) {

    final Office office = Office.findById(id);
    notFoundIfNull(office);

    // TODO: if( nessuna persona nella sede?? ) {}
    office.delete();
    flash.success(Web.msgDeleted(Office.class));
    Institutes.index();
  }

  /**
   * Metodo che renderizza la pagina di trasferimento massivo di personale.
   */
  @PostOnly
  public static void massiveTransfer() {
    List<Office> activeOffices = officeDao.allEnabledOffices();
    List<Office> destinationOffices = activeOffices;
    render(activeOffices, destinationOffices);
  }

  /**
   * Completa il trasferimento delle persone da una sede ad un'altra.
   * L'afferenza alla sede di provenienza viene chiusa il giorno precedente la data di decorrenza
   * e ne viene aperta una nuova sulla sede di destinazione a partire dalla data di decorrenza.
   *
   * @param sourceOffice la sede di provenienza
   * @param destinationOffice la sede di destinazione
   * @param transferDate la data di decorrenza del trasferimento
   */
  @PostOnly
  public static void executeTransfer(Office sourceOffice, Office destinationOffice,
      LocalDate transferDate) {
    Preconditions.checkNotNull(sourceOffice);
    Preconditions.checkNotNull(destinationOffice);

    rules.checkIfPermitted(sourceOffice);
    rules.checkIfPermitted(destinationOffice);

    if (transferDate == null) {
      flash.error("Specificare la data di decorrenza del trasferimento");
      massiveTransfer();
    }

    List<Person> people = personDao.byOffice(sourceOffice);
    final List<String> servicesMessages = Lists.newArrayList();
    people.stream().forEach(p -> {
      // i ruoli vanno letti prima del trasferimento, che rimuove quelli sulla sede di provenienza
      List<UsersRolesOffices> uroList = uroDao.getUsersRolesOfficesByUser(p.getUser());
      // termina servizi, gruppi e ruoli sulla sede di provenienza
      personOfficeManager.changeOffice(p, destinationOffice, transferDate).getMessages()
          .forEach(m -> servicesMessages.add(p.getFullname() + ": " + m));
      p.save();

      if (transferDate.isAfter(LocalDate.now())) {
        // fino alla decorrenza le persone restano nella sede di provenienza, con i loro ruoli
        if (uroList.stream().anyMatch(uro -> uro.getOffice().equals(sourceOffice)
            && !Role.EMPLOYEE.equals(uro.getRole().getName()))) {
          servicesMessages.add(p.getFullname() + ": i ruoli sulla sede di provenienza saranno "
              + "rimossi alla decorrenza, quelli sulla nuova sede vanno assegnati");
        }
        return;
      }
      for (UsersRolesOffices uro : uroList) {
        officeManager.setUro(p.getUser(), destinationOffice, uro.getRole());
        if (uro.isPersistent()) {
          uro.delete();
        }
      }
    });

    servicesMessages.forEach(m -> log.info("Trasferimento massivo, {}", m));
    flash.success("Spostate %s persone da %s a %s.%s", people.size(), sourceOffice,
        destinationOffice, servicesMessages.isEmpty() ? ""
            : " Effetti sulla sede di provenienza: " + FlashMessages.join(servicesMessages));
    Administration.utilities();
  }

  /**
   * Metodo che renderizza la pagina di trasferimento delle configurazioni della sede.
   */
  @PostOnly
  public static void copyConfiguration() {
    List<Office> activeOffices = officeDao.allEnabledOffices();
    List<Office> destinationOffices = activeOffices;
    render(activeOffices, destinationOffices);
  }
  
  /**
   * Metodo che renderizza la pagina di verifica di quante sedi stiano usando ePAS.
   */
  public static void checkWhoNotUseEpas() {
    Map<Office, List<BigDecimal>> map = Maps.newHashMap();
    List<Office> activeOffices = officeDao.allEnabledOffices();
    for (Office office : activeOffices) {
      log.debug("Analizzo la sede {}", office.getName());
      if (office.getId() == 821 || office.getId() == 822 || office.getId() == 823) {
        log.debug("IASI");
      }
      int peopleToInitialize = 0;
      List<Person> personList = personDao.activeWithNumber(office);
      List<IWrapperPerson> list =
          FluentIterable.from(personList).transform(wrapperFunctionFactory.person()).toList();
      for (IWrapperPerson wp : list) {
        log.debug("Analizzo {}", wp.getValue().getFullname());
        if (wp.currentContractInitializationMissing()) {
          log.debug("Manca inizializzazione per {}", wp.getValue().getFullname());
          peopleToInitialize ++;
        }
      }
      List<BigDecimal> people = Lists.newArrayList();
      people.add(BigDecimal.valueOf(personList.size()));
      people.add(BigDecimal.valueOf(peopleToInitialize));
      if (peopleToInitialize > 0) {
        BigDecimal risultato =
            BigDecimal.valueOf(peopleToInitialize).divide(BigDecimal.valueOf(personList.size()), 2, RoundingMode.HALF_UP);
        people.add(risultato);
      } else {
        people.add(BigDecimal.valueOf(0));
      }
      
      map.put(office, people);
      
    }
    render(map);
  }

}
