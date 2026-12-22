/*
 * Copyright (C) 2024  Consiglio Nazionale delle Ricerche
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
package manager.services.absences;

import com.google.common.base.Verify;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import dao.absences.AbsenceComponentDao;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.stream.Collectors;
import models.Person;
import models.absences.AbsenceType;
import models.absences.CategoryGroupAbsenceType;
import models.absences.CategoryTab;
import models.absences.GroupAbsenceType;
import models.absences.JustifiedType;
import models.absences.JustifiedType.JustifiedTypeName;
import models.absences.definitions.DefaultGroup;
import org.joda.time.LocalDate;

/**
 * Contiene le informazioni per generare e controlla la
 * form di inserimento/modifica assenze.
 */
public class AbsenceForm {

  /**
   * Codici da mostrare per primi nella form di inserimento, per nome del gruppo.
   * Gli altri codici del gruppo seguono in ordine alfabetico.
   */
  private static final Map<String, List<String>> CODES_PRIORITY_BY_GROUP = Map.of(
      DefaultGroup.G_LAGILE.name(), List.of("LAGILEBP", "LAGILE"),
      DefaultGroup.G_39LA.name(), List.of("39LABP", "39LA"),
      DefaultGroup.TELELAVORO.name(), List.of("103BP", "103"));
  
  public Person person;
  
  //permission check
  public List<GroupAbsenceType> groupsPermitted = Lists.newArrayList();
  public SortedMap<Integer, CategoryTab> tabsVisibile = Maps.newTreeMap();
  boolean permissionDenied = false;
  
  //tab selected
  public CategoryTab categoryTabSelected;
  
  //switch group
  
  private SortedMap<Integer, Set<CategoryGroupAbsenceType>> categoriesByPriority = 
      Maps.newTreeMap();
  private Map<CategoryGroupAbsenceType, List<GroupAbsenceType>> groupsByCategory =
      Maps.newHashMap();    //la lista dei gruppi è ordinata per priorità
  public GroupAbsenceType groupSelected;
  
  // switch date
  public LocalDate from;
  public LocalDate to;
  
  //for those absences who need future recovery of time
  public LocalDate recoveryDate;

  //automatic choice
  public boolean automaticChoiceExists;
  public boolean automaticChoiceSelected;
  
  //switch absenceType
  public List<AbsenceType> absenceTypes = Lists.newArrayList();
  public AbsenceType absenceTypeSelected;
  
  //switch justifiedType
  public List<JustifiedType> justifiedTypes = Lists.newArrayList();
  public JustifiedType justifiedTypeSelected;
  
  //quantity
  public Integer minutes = 0;
  public Integer hours = 0;
  
  /**
   * Constructor.
   *
   * @param person person
   * @param from from 
   * @param to to
   * @param groupAbsenceType group
   * @param absenceType absenceType 
   * @param justifiedType justifiedType
   * @param hours hours
   * @param minutes minutes
   * @param absenceComponentDao inj
   * @param absenceEngineUtility inj
   */
  protected AbsenceForm(Person person, LocalDate from, LocalDate to, 
      LocalDate recoveryDate, GroupAbsenceType groupAbsenceType, 
      AbsenceType absenceType, JustifiedType justifiedType, 
      Integer hours, Integer minutes, List<GroupAbsenceType> groupsPermitted,
      AbsenceComponentDao absenceComponentDao, AbsenceEngineUtility absenceEngineUtility) {   
    
    this.person = person;
    this.groupSelected = groupAbsenceType;
    this.from = from;
    if (to != null) {
      this.to = to;
    } else {
      this.to = from;
    }
    
    this.groupsPermitted = groupsPermitted;
    
    //calcolo delle tab visibili
    this.setTabsVisible();

    // generazione della lista dei gruppi della richiesta
    this.categoryTabSelected = groupAbsenceType.getCategory().getTab();

    Set<CategoryGroupAbsenceType> personCategoryGroupsInTab =
        this.categoryTabSelected.getCategoryGroupAbsenceTypes();

    for (CategoryGroupAbsenceType categoryInTab : personCategoryGroupsInTab) {

      // Solo i gruppi che l'utente può inserire per la persona: scegliere un gruppo non
      // permesso fallirebbe la verifica in AbsenceService.buildAbsenceForm.
      // Né i gruppi senza codici prendibili alla data (es. proroga ferie scaduta), tranne quello
      // selezionato (#745).
      List<GroupAbsenceType> groupsInCategory = categoryInTab.orderedGroupsInCategory(true)
          .stream().filter(groupsPermitted::contains)
          .filter(group -> group.equals(groupAbsenceType) || hasTakableCodes(group, from))
          .collect(Collectors.toList());
      if (groupsInCategory.isEmpty()) {
        continue;
      }

      // aggiungo la categoria alla mappa
      Set<CategoryGroupAbsenceType> categoriesSamePriority = 
          this.categoriesByPriority.get(categoryInTab.getPriority());
      if (categoriesSamePriority == null) {
        categoriesSamePriority = Sets.newHashSet();
        categoriesByPriority.put(categoryInTab.getPriority(), categoriesSamePriority);
      }
      categoriesSamePriority.add(categoryInTab);
      
      groupsByCategory.put(categoryInTab, groupsInCategory);
    }
    
    // i tipi assenza selezionabili
    GroupAbsenceType current = groupAbsenceType;
    SortedMap<String, AbsenceType> typeConsidered = Maps.newTreeMap();
    // Nel lavoro agile e nel telelavoro si propone per primo il codice con buono pasto.
    final List<String> codesPriority = CODES_PRIORITY_BY_GROUP.get(current.getName());
    if (codesPriority != null) {
      Comparator<String> cmp = Comparator
          .comparingInt((String c) -> {
            int i = codesPriority.indexOf(c);
            return i < 0 ? Integer.MAX_VALUE : i;
          })
          .thenComparing(Comparator.naturalOrder());
      typeConsidered = Maps.newTreeMap(cmp);
    }
        
    // TODO: dovrebbre essere anche funzione di to
    for (AbsenceType takable : takableCodes(current, from)) {
      typeConsidered.put(takable.getCode(), takable);
    }
    if (typeConsidered.isEmpty()) {
      // Nessun codice del gruppo è prendibile alla data (es. proroga ferie scaduta): si
      // propongono comunque i codici del gruppo e il report di inserimento segnala che sono
      // scaduti, invece di un errore 500 (#745).
      for (AbsenceType takable : allTakableCodes(current)) {
        typeConsidered.put(takable.getCode(), takable);
      }
    }
    if (absenceType != null && !typeConsidered.containsValue(absenceType)
        && allTakableCodes(current).contains(absenceType)) {
      // Il tipo richiesto è del gruppo ma scaduto alla data: resta selezionato e il report di
      // inserimento segnala che è scaduto (#749).
      typeConsidered.put(absenceType.getCode(), absenceType);
    }
    this.absenceTypes = Lists.newArrayList(typeConsidered.values());
    
    // esistenza gestione automatica: i tipi giustificativi automatici
    List<JustifiedType> automaticJustifiedTypes = absenceComponentDao.justifiedTypes(
        absenceEngineUtility.automaticJustifiedType(groupAbsenceType)); 
    if (!automaticJustifiedTypes.isEmpty()) {
      this.automaticChoiceExists = true;
    }
    
    // scelta del tipo di assenza selezionato e dei tipi giustificativi possibili

    if (absenceType == null && this.automaticChoiceExists) {
      // se non ho specificato il tipo ed esiste una gestione automatica utilizzo quella
      this.automaticChoiceSelected = true;
      this.justifiedTypes = automaticJustifiedTypes;
      
    } else if (absenceType == null && !this.automaticChoiceExists) {
      // se non ho specificato il tipo e non esiste una gestione automatica utilizzo il primo tipo
      this.absenceTypeSelected = this.absenceTypes.iterator().next();
      this.justifiedTypes = Lists.newArrayList(this.absenceTypeSelected
          .getJustifiedTypesPermitted());

    } else if (absenceType != null) {
      // ho specificato il tipo
      Verify.verify(this.absenceTypes.contains(absenceType));
      this.absenceTypeSelected = absenceType;
      this.justifiedTypes = Lists.newArrayList(absenceType.getJustifiedTypesPermitted());
    }
    
    if (justifiedType != null && this.justifiedTypes.contains(justifiedType)) {
      this.justifiedTypeSelected = justifiedType;
    } else {
      this.justifiedTypeSelected = this.justifiedTypes.iterator().next();
    }

    
    if (this.justifiedTypeSelected.getName().equals(JustifiedTypeName.recover_time)) {
      this.recoveryDate = from.plusDays(1);
    } else {
      this.recoveryDate = null;
    }
    if (recoveryDate != null) {
      this.recoveryDate = recoveryDate;
    }
    
    if (minutes != null) {
      this.minutes = minutes;
    }
    if (hours != null) {
      this.hours = hours;
    } 
    if (this.minutes <= 0 && this.hours <= 0) {
      this.hours = 1;
      this.minutes = 0;
    }

    return;
  }
  
  /**
   * I codici prendibili del gruppo e dei gruppi successivi della catena, anche se scaduti.
   *
   * @param group gruppo
   * @return codici
   */
  public static List<AbsenceType> allTakableCodes(GroupAbsenceType group) {
    List<AbsenceType> codes = Lists.newArrayList();
    GroupAbsenceType current = group;
    while (current != null) {
      if (current.getTakableAbsenceBehaviour() != null) {
        codes.addAll(current.getTakableAbsenceBehaviour().getTakableCodes());
      }
      current = current.getNextGroupToCheck();
    }
    return codes;
  }

  /**
   * I codici prendibili del gruppo e dei gruppi successivi della catena non scaduti alla data.
   *
   * @param group gruppo
   * @param date data (se nulla oggi)
   * @return codici
   */
  public static List<AbsenceType> takableCodes(GroupAbsenceType group, LocalDate date) {
    final LocalDate day = Optional.ofNullable(date).orElse(LocalDate.now());
    return allTakableCodes(group).stream()
        .filter(code -> !code.isExpired(day)).collect(Collectors.toList());
  }

  /**
   * Se il gruppo ha almeno un codice prendibile non scaduto alla data.
   *
   * @param group gruppo
   * @param date data (se nulla oggi)
   * @return esito
   */
  public static boolean hasTakableCodes(GroupAbsenceType group, LocalDate date) {
    return !takableCodes(group, date).isEmpty();
  }

  /**
   * Le categorie (ordinate per priorità).
   *
   * @return list
   */
  public List<CategoryGroupAbsenceType> categories() {
    List<CategoryGroupAbsenceType> categories = Lists.newArrayList();
    for (Set<CategoryGroupAbsenceType> set : categoriesByPriority.values()) {
      categories.addAll(set);
    }
    return categories;
  }
  
  /**
   * I gruppi della categoria (già ordinati per priorità).
   *
   * @param category categoria
   */
  public List<GroupAbsenceType> groupsForCategory(CategoryGroupAbsenceType category) {
    return groupsByCategory.get(category);
  }
  
  /**
   * I gruppi.
   */
  public List<GroupAbsenceType> groups() {
    List<GroupAbsenceType> groups = Lists.newArrayList();
    for (List<GroupAbsenceType> set : this.groupsByCategory.values()) {
      groups.addAll(set);
    }
    return groups;
  }
  
  public boolean hasGroupChoice() {
    return groups().size() > 1;
  }
  
  /**
   * Se la form ha una scelta sul tipo assenza.
   *
   * @return esito
   */
  public boolean hasAbsenceTypeChoice() {
    int choices = absenceTypes.size();
    return choices > 1;
  }
  
  /**
   * Verifica se ha un unico tipo di assenza impostato.
   */
  public AbsenceType theOnlyAbsenceType() {
    Verify.verify(!hasAbsenceTypeChoice());
    return this.absenceTypes.get(0);
  }
  
  /**
   * Verifica se ci sono più tipologie di giustificazione dell'orario.
   */
  public boolean hasJustifiedTypeChoice() {
    return justifiedTypes.size() > 1;
  }
  
  /**
   * Verifica se la giustificazione oraria selezionata è con minuti e ore.
   */
  public boolean hasHourMinutesChoice() {
    return justifiedTypeSelected.getName().equals(JustifiedTypeName.specified_minutes)
        || justifiedTypeSelected.getName().equals(JustifiedTypeName.specified_minutes_limit);
  }
  
  /**
   * Verifica se la giustificazione selezionata è quella che assegna tutto il giorno.
   */
  public boolean hasToChoice() {
    return justifiedTypeSelected.getName().equals(JustifiedTypeName.all_day);
  }
  
  /**
   * Le ore inseribili per questa richiesta.
   */
  public List<Integer> selectableHours() {
    List<Integer> hours = Lists.newArrayList();
    for (int i = 0; i <= 7; i++) {
      hours.add(i);
    }
    return hours;
  }
  
  /**
   * I minuti inseribili per questa richiesta.
   */
  public List<Integer> selectableMinutes() {
    List<Integer> hours = Lists.newArrayList();
    for (int i = 0; i <= 59; i++) {
      hours.add(i);
    }
    return hours;
  }
  
  /**
   * Setter per le tab visibili a partire dai groupsPermitted.
   */
  private void setTabsVisible() {
    for (GroupAbsenceType group : this.groupsPermitted) {
      if (group.isAutomatic()) { 
        continue;
      }
      this.tabsVisibile.put(group.getCategory().getTab().getPriority(), 
          group.getCategory().getTab());
    }
  }

}
