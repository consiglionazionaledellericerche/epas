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

package helpers.jpa;

import org.hibernate.boot.model.TypeContributions;
import org.hibernate.boot.model.TypeContributor;
import org.hibernate.service.ServiceRegistry;
import org.hibernate.usertype.CompositeUserType;
import org.hibernate.usertype.UserType;
import org.jadira.usertype.dateandtime.joda.integrator.UserTypeJodaTimeHibernateIntegrator;

/**
 * Registra i tipi Joda-Time di jadira (LocalDate, LocalDateTime, ...) prima della costruzione
 * dei metadati di Hibernate.
 *
 * <p>Con jadira.usertype.autoRegisterUserTypes l'integrator di jadira registra i tipi solo
 * dopo la costruzione dei metadati: con Hibernate 5.4 funzionava perché il tipo delle
 * proprietà era risolto in modo pigro, con Hibernate 5.6 (Play 1.9) i campi Joda risultano già
 * mappati come Serializable (bytea/varbinary). Il contributor è registrato in
 * conf/META-INF/services/org.hibernate.boot.model.TypeContributor.</p>
 */
public class JodaTimeTypeContributor extends UserTypeJodaTimeHibernateIntegrator
    implements TypeContributor {

  @Override
  public void contribute(TypeContributions typeContributions, ServiceRegistry serviceRegistry) {
    for (UserType userType : getUserTypes()) {
      typeContributions.contributeType(userType, userType.returnedClass().getName());
    }
    for (CompositeUserType userType : getCompositeUserTypes()) {
      typeContributions.contributeType(userType, userType.returnedClass().getName());
    }
  }
}
