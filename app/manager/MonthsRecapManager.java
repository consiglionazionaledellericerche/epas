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

package manager;

import com.google.common.base.Optional;
import com.google.common.collect.Lists;
import dao.AbsenceDao;
import dao.CompetenceDao;
import dao.PersonDayDao;
import dao.wrapper.IWrapperFactory;
import it.cnr.iit.epas.DateInterval;
import it.cnr.iit.epas.DateUtility;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import manager.configurations.ConfigurationManager;
import manager.configurations.EpasParam;
import manager.recaps.OfficeMonthRecap;
import manager.recaps.personstamping.PersonStampingDayRecap;
import manager.recaps.personstamping.PersonStampingRecap;
import manager.recaps.personstamping.PersonStampingRecapFactory;
import models.Competence;
import models.Contract;
import models.ContractMonthRecap;
import models.Office;
import models.Person;
import models.PersonDay;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.joda.time.DateTimeConstants;
import org.joda.time.LocalDate;
import org.joda.time.MonthDay;
import org.joda.time.YearMonth;


/**
 * Manager per la gestione dei riepiloghi mensili.
 */
@Slf4j
public class MonthsRecapManager {

  private static final String COMPENSATORY_REST = "91";

  private final PersonStampingRecapFactory stampingsRecapFactory;
  private final ConfigurationManager configurationManager;
  private final IWrapperFactory wrapperFactory;
  private final PersonDayDao personDayDao;
  private final AbsenceDao absenceDao;
  private final CompetenceDao competenceDao;

  /**
   * Costruttore per l'injection.
   */
  @Inject
  public MonthsRecapManager(PersonStampingRecapFactory stampingsRecapFactory,
      ConfigurationManager configurationManager, IWrapperFactory wrapperFactory,
      PersonDayDao personDayDao, AbsenceDao absenceDao, CompetenceDao competenceDao) {
    this.stampingsRecapFactory = stampingsRecapFactory;
    this.configurationManager = configurationManager;
    this.wrapperFactory = wrapperFactory;
    this.personDayDao = personDayDao;
    this.absenceDao = absenceDao;
    this.competenceDao = competenceDao;
  }

  /**
   * I riepiloghi del mese dei contratti della persona visti dalla sede: uno per ogni contratto
   * con il riepilogo del mese e con almeno un giorno di afferenza alla sede.
   *
   * @param person la persona
   * @param yearMonth il mese
   * @param office la sede che consulta il riepilogo
   * @return i riepiloghi, ordinati per data di inizio del contratto.
   */
  public List<OfficeMonthRecap> officeRecaps(Person person, YearMonth yearMonth, Office office) {
    final LocalDate monthBegin = yearMonth.toLocalDate(1);
    final LocalDate monthEnd = monthBegin.dayOfMonth().withMaximumValue();
    final List<Contract> contracts = Lists.newArrayList(person.getContracts());
    contracts.sort(Comparator.comparing(Contract::getBeginDate));

    final Set<LocalDate> officeDays = person.getDaysInOffice(office, monthBegin, monthEnd);
    // senza afferenze o con tutti i giorni nella sede valgono i totali del mese già calcolati
    final boolean allInOffice = person.getPersonOffices().isEmpty() || contracts.stream()
        .allMatch(c -> officeDays.containsAll(contractDays(c, monthBegin, monthEnd)));

    final List<OfficeMonthRecap> recaps = Lists.newArrayList();
    // gli straordinari vanno solo all'ultimo contratto del mese, come nel riepilogo intero
    boolean overtimeAssigned = false;
    for (Contract contract : Lists.reverse(contracts)) {
      final Optional<ContractMonthRecap> cmr =
          wrapperFactory.create(contract).getContractMonthRecap(yearMonth);
      if (!cmr.isPresent()) {
        continue;
      }
      if (allInOffice) {
        recaps.add(wholeMonthRecap(person, cmr.get()));
        continue;
      }
      final List<LocalDate> contractDays = contractDays(contract, monthBegin, monthEnd);
      if (contractDays.stream().noneMatch(officeDays::contains)) {
        continue;
      }
      recaps.add(officeDaysRecap(person, contract, cmr.get(), office, officeDays,
          !officeDays.containsAll(contractDays), !overtimeAssigned));
      overtimeAssigned = true;
    }
    return Lists.reverse(recaps);
  }

  private OfficeMonthRecap wholeMonthRecap(Person person, ContractMonthRecap cmr) {
    return OfficeMonthRecap.builder().person(person).contractRecap(cmr).partial(false)
        .progressivo(cmr.getProgressivoFinaleMese())
        .oreLavorate(cmr.getOreLavorate())
        .recoveryDayUsed(cmr.getRecoveryDayUsed())
        .straordinariMinutiS1(cmr.getStraordinariMinutiS1Print())
        .straordinariMinutiS2(cmr.getStraordinariMinutiS2Print())
        .straordinariMinutiS3(cmr.getStraordinariMinutiS3Print())
        .build();
  }

  private OfficeMonthRecap officeDaysRecap(Person person, Contract contract,
      ContractMonthRecap cmr, Office office, Set<LocalDate> officeDays, boolean partial,
      boolean withOvertime) {
    final LocalDate monthBegin = new LocalDate(cmr.getYear(), cmr.getMonth(), 1);
    final LocalDate monthEnd = monthBegin.dayOfMonth().withMaximumValue();
    int progressivo = 0;
    int oreLavorate = 0;
    int riposi = 0;
    final DateInterval interval = DateUtility.intervalIntersection(
        new DateInterval(monthBegin, monthEnd),
        wrapperFactory.create(contract).getContractDatabaseInterval());
    if (interval != null) {
      // come nel riepilogo del contratto il giorno di oggi, non concluso, non è considerato
      final LocalDate today = LocalDate.now();
      for (PersonDay pd : personDayDao.getPersonDayInPeriod(person, interval.getBegin(),
          Optional.of(interval.getEnd()))) {
        if (officeDays.contains(pd.getDate()) && pd.getDate().isBefore(today)) {
          progressivo += pd.getDifference();
          oreLavorate += pd.getTimeAtWork();
        }
      }
      riposi = (int) absenceDao.absenceInPeriod(person, interval.getBegin(), interval.getEnd(),
          COMPENSATORY_REST).stream().filter(a -> officeDays.contains(a.getAbsenceDate()))
          .count();
    }
    return OfficeMonthRecap.builder().person(person).contractRecap(cmr).partial(partial)
        .progressivo(progressivo).oreLavorate(oreLavorate).recoveryDayUsed(riposi)
        .straordinariMinutiS1(withOvertime ? overtime(person, cmr, office, "S1") : 0)
        .straordinariMinutiS2(withOvertime ? overtime(person, cmr, office, "S2") : 0)
        .straordinariMinutiS3(withOvertime ? overtime(person, cmr, office, "S3") : 0)
        .build();
  }

  /**
   * I minuti di straordinario approvati nel mese dalla sede.
   */
  private int overtime(Person person, ContractMonthRecap cmr, Office office, String code) {
    return competenceDao.competenceInMonth(person, cmr.getYear(), cmr.getMonth(),
        Optional.<List<String>>of(Lists.newArrayList(code))).stream()
        .filter(c -> office.equals(c.getOffice()))
        .mapToInt(Competence::getValueApproved).sum() * DateTimeConstants.MINUTES_PER_HOUR;
  }

  /**
   * I giorni del mese compresi nel contratto.
   */
  private List<LocalDate> contractDays(Contract contract, LocalDate monthBegin,
      LocalDate monthEnd) {
    final DateInterval interval = DateUtility.intervalIntersection(
        new DateInterval(monthBegin, monthEnd),
        wrapperFactory.create(contract).getContractDateInterval());
    final List<LocalDate> days = Lists.newArrayList();
    if (interval != null) {
      for (LocalDate day = interval.getBegin(); !day.isAfter(interval.getEnd());
          day = day.plusDays(1)) {
        days.add(day);
      }
    }
    return days;
  }

  private final String covid19 = "COVID19";
  private final String covid19bp = "COVID19BP";
  private final String lagile = "LAGILE";
  private final String lagilebp = "LAGILEBP";
  
  /**
   * Genera il file da esportare contenente la situazione riepilogativa sulla sede nell'anno/mese
   * relativa a smart working.
   *
   * @return il file contenente le info su smart working/lavoro in sede.
   * @throws IOException eccezione di input/output
   */
  public InputStream buildFile(YearMonth yearMonth, List<Person> personList, Office office) 
      throws IOException {
    LocalDate beginDate = new LocalDate(yearMonth.getYear(), yearMonth.getMonthOfYear(), 1);
    
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ZipOutputStream zos = new ZipOutputStream(out);
    byte[] buffer = new byte[1024];
    // genero il file excel...
    File file = File.createTempFile(
        "riepilogo-" + DateUtility.fromIntToStringMonth(beginDate.getMonthOfYear()) + "-"
        + beginDate.getYear(), ".xls");

    Workbook wb = new HSSFWorkbook();
    String sheetname = "RIEPILOGO " 
        + DateUtility.fromIntToStringMonth(yearMonth.getMonthOfYear()) + yearMonth.getYear();

    Sheet sheet = wb.createSheet(sheetname);
    Row row = sheet.createRow(0);
    sheet.setColumnWidth(0, 30 * 256);
    row.setHeightInPoints(30);
    Cell cell = row.createCell(0);
    cell.setCellValue("DIPENDENTE");
    cell.setCellStyle(createHeader(wb, Optional.absent(), office));
    LocalDate endDate = beginDate.dayOfMonth().withMaximumValue();
    for (int cellnum = 1; cellnum <= endDate.getDayOfMonth(); cellnum++) {
      cell = row.createCell(cellnum);
      LocalDate date = new LocalDate(yearMonth.getYear(), yearMonth.getMonthOfYear(), cellnum);     

      cell.setCellStyle(createHeader(wb, Optional.of(date), office));
      cell.setCellValue(date.dayOfWeek().getAsShortText() + "\n" + date.dayOfMonth().getAsText()); 
      
      
    }
    int rownum = 1;
    // scorro la lista delle persone per cui devo fare l'esportazione...
    for (Person person : personList) {
      //log.debug("Mi occupo di: {}", person.fullName());
      row = sheet.createRow(rownum);
      row.setHeightInPoints(30);
      // solo i giorni di afferenza alla sede
      final Optional<Set<LocalDate>> visibleDays = person.getPersonOffices().isEmpty()
          ? Optional.absent() : Optional.of(person.getDaysInOffice(office, beginDate, endDate));
      PersonStampingRecap psDto = stampingsRecapFactory.create(person, beginDate.getYear(),
          beginDate.getMonthOfYear(), false, visibleDays);
      // aggiorno il file aggiungendo un nuovo foglio per ogni persona...
      file = createFileXlsToExport(psDto, file, wb, row);

      rownum++;
    }
    // faccio lo stream da inviare al chiamante...
    FileInputStream in = new FileInputStream(file);
    try {
      zos.putNextEntry(new ZipEntry(file.getName()));
      int length;
      while ((length = in.read(buffer)) > 0) {
        zos.write(buffer, 0, length);
      }
    } catch (IOException ex) {
      ex.printStackTrace();
    }
    in.close();
    file.delete();
    zos.closeEntry();
    zos.close();

    return new ByteArrayInputStream(out.toByteArray());
  }

  private File createFileXlsToExport(PersonStampingRecap psDto, File file, Workbook wb, Row row)
      throws IOException {
    
    CellStyle holiday = wb.createCellStyle();
    holiday.setAlignment(HorizontalAlignment.CENTER);
    holiday.setBorderLeft(BorderStyle.MEDIUM);
    holiday.setBorderRight(BorderStyle.MEDIUM);
    holiday.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
    holiday.setFillBackgroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
    holiday.setFillPattern(FillPatternType.SOLID_FOREGROUND);
    
    CellStyle workingDay = wb.createCellStyle();    
    workingDay.setAlignment(HorizontalAlignment.CENTER);

    
    Font font = wb.createFont();
    font.setFontHeightInPoints((short) 12);
    CellStyle cs = wb.createCellStyle();
    cs.setFont(font);
    cs.setBorderBottom(BorderStyle.DOUBLE);
    cs.setAlignment(HorizontalAlignment.CENTER);
    try {
      FileOutputStream out = new FileOutputStream(file);
      Cell cell = row.createCell(0);
      cell.setCellStyle(createCell(wb));
      cell.setCellValue(psDto.person.fullName());

      for (PersonStampingDayRecap day : psDto.daysRecap) {
        cell = row.createCell(day.personDay.getDate().getDayOfMonth());
        cell.setCellStyle(cs);
        if (day.personDay.isHoliday()) {
          cell.setCellStyle(holiday);
        } else {
          cell.setCellStyle(workingDay);
        }
        if (!day.personDay.getAbsences().isEmpty() 
            && (day.personDay.getAbsences().get(0).getAbsenceType().getCode()
                .equalsIgnoreCase(covid19) 
            || day.personDay.getAbsences().get(0).getAbsenceType().getCode()
                .equalsIgnoreCase(covid19bp)
            || day.personDay.getAbsences().get(0).getAbsenceType().getCode()
                .equalsIgnoreCase(lagile)
            || day.personDay.getAbsences().get(0).getAbsenceType().getCode()
                .equalsIgnoreCase(lagilebp)
            )) {
          cell.setCellValue("SW");
        } else if (!day.personDay.getStampings().isEmpty()) {
          cell.setCellValue("In sede");
        } else {
          cell.setCellValue("-");
        }        
      }

      try {
        wb.write(out);
        wb.close();
        out.close();
      } catch (IOException ex) {
        log.error("problema in chiusura stream");
        ex.printStackTrace();
      }
    } catch (IllegalArgumentException | FileNotFoundException ex) {
      log.error("Problema in riconoscimento file");
      ex.printStackTrace();
    }
    return file;
  }


  /**
   * Genera lo stile delle celle di intestazione.
   *
   * @param wb il workbook su cui applicare lo stile
   * @return lo stile per una cella di intestazione.
   */
  private CellStyle createCell(Workbook wb) {

    Font font = wb.createFont();
    font.setFontHeightInPoints((short) 12);
    CellStyle cs = wb.createCellStyle();
    cs.setFont(font);
    cs.setBorderBottom(BorderStyle.DOUBLE);
    cs.setAlignment(HorizontalAlignment.CENTER);
    return cs;
  }

  /**
   * Genera lo stile delle celle di intestazione.
   *
   * @param wb il workbook su cui applicare lo stile
   * @return lo stile per una cella di intestazione.
   */
  private CellStyle createHeader(Workbook wb, Optional<LocalDate> date, Office office) {

    Font font = wb.createFont();
    font.setFontHeightInPoints((short) 12);
    font.setBold(true);
    CellStyle cs = wb.createCellStyle();
    cs.setFont(font);
    cs.setBorderBottom(BorderStyle.DOUBLE);
    cs.setAlignment(HorizontalAlignment.CENTER);
    cs.setBorderLeft(BorderStyle.MEDIUM);
    cs.setBorderRight(BorderStyle.MEDIUM); 
    if (date.isPresent()) {
      MonthDay patron = (MonthDay) configurationManager
          .configValue(office, EpasParam.DAY_OF_PATRON, date.get());
      if (DateUtility.isGeneralHoliday(Optional.of(patron), date.get()) 
          || date.get().getDayOfWeek() == DateTimeConstants.SATURDAY 
          || date.get().getDayOfWeek() == DateTimeConstants.SUNDAY) {
        log.debug("Applico lo stile per il festivo");        
        cs.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
        cs.setFillBackgroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
        cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);        
      } 
    }
    
    return cs;
  }

}