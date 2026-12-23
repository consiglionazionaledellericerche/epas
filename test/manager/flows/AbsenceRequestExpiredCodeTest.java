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

package manager.flows;

import common.injection.StaticInject;
import javax.inject.Inject;
import manager.services.absences.AbsenceService;
import models.flows.AbsenceRequest;
import models.flows.enumerate.AbsenceRequestEventType;
import models.flows.enumerate.AbsenceRequestType;
import org.joda.time.LocalDateTime;
import org.junit.Before;
import org.junit.Test;
import play.test.UnitTest;

/**
 * Una richiesta con un codice non valido nei giorni richiesti non si approva e il suo flusso non
 * si chiude: altrimenti risulterebbe approvata senza inserire assenze (#749).
 */
@StaticInject
public class AbsenceRequestExpiredCodeTest extends UnitTest {

  @Inject
  private static AbsenceRequestManager absenceRequestManager;
  @Inject
  private static AbsenceService absenceService;

  @Before
  public void initAbsenceTypes() {
    absenceService.enumInitializator();
  }

  /**
   * Richiesta di ferie prorogate 2024 (31_2024, valido fino al 1/7/2026) per dicembre 2026, già
   * approvata da tutti.
   */
  private static AbsenceRequest expiredVacationDelayRequest() {
    AbsenceRequest absenceRequest = new AbsenceRequest();
    absenceRequest.setType(AbsenceRequestType.VACATION_DELAY_REQUEST);
    absenceRequest.setAbsenceCode("31_2024");
    absenceRequest.setStartAt(new LocalDateTime(2026, 12, 1, 0, 0));
    absenceRequest.setEndTo(new LocalDateTime(2026, 12, 2, 0, 0));
    absenceRequest.setFlowStarted(true);
    absenceRequest.setManagerApproved(LocalDateTime.now());
    absenceRequest.setAdministrativeApproved(LocalDateTime.now());
    absenceRequest.setOfficeHeadApproved(LocalDateTime.now());
    return absenceRequest;
  }

  @Test
  public void expiredCodeIsAProblem() {
    assertTrue(absenceRequestManager.expiredCodeProblem(expiredVacationDelayRequest())
        .isPresent());
  }

  @Test
  public void validCodeIsNotAProblem() {
    AbsenceRequest absenceRequest = expiredVacationDelayRequest();
    absenceRequest.setAbsenceCode("31_2024");
    absenceRequest.setStartAt(new LocalDateTime(2026, 3, 2, 0, 0));
    absenceRequest.setEndTo(new LocalDateTime(2026, 3, 3, 0, 0));
    assertFalse(absenceRequestManager.expiredCodeProblem(absenceRequest).isPresent());
    // senza codice (es. ferie con scelta automatica) non c'è niente da controllare
    absenceRequest.setAbsenceCode(null);
    assertFalse(absenceRequestManager.expiredCodeProblem(absenceRequest).isPresent());
  }

  /**
   * Se il codice scade dopo l'inizio la richiesta resta approvabile e, come prima, si inseriscono
   * i giorni in cui il codice è valido.
   */
  @Test
  public void codeExpiringInsideTheRequestIsNotAProblem() {
    AbsenceRequest absenceRequest = expiredVacationDelayRequest();
    absenceRequest.setStartAt(new LocalDateTime(2026, 6, 30, 0, 0));
    absenceRequest.setEndTo(new LocalDateTime(2026, 7, 3, 0, 0));
    assertFalse(absenceRequestManager.expiredCodeProblem(absenceRequest).isPresent());
  }

  /**
   * Una richiesta che inizia prima della validità del codice non si approva.
   */
  @Test
  public void codeNotYetValidAtStartIsAProblem() {
    AbsenceRequest absenceRequest = expiredVacationDelayRequest();
    absenceRequest.setStartAt(new LocalDateTime(2025, 11, 28, 0, 0));
    absenceRequest.setEndTo(new LocalDateTime(2025, 12, 2, 0, 0));
    assertTrue(absenceRequestManager.expiredCodeProblem(absenceRequest).isPresent());
  }

  @Test
  public void approvalEventIsRefused() {
    AbsenceRequest absenceRequest = expiredVacationDelayRequest();
    assertTrue(absenceRequestManager.checkAbsenceRequestEvent(absenceRequest, null,
        AbsenceRequestEventType.COMPLETE).isPresent());
  }

  @Test
  public void flowIsNotCompleted() {
    AbsenceRequest absenceRequest = expiredVacationDelayRequest();
    assertTrue(absenceRequest.isFullyApproved());
    assertFalse(absenceRequestManager.checkAndCompleteFlow(absenceRequest).isPresent());
    assertFalse(absenceRequest.isFlowEnded());
  }
}
