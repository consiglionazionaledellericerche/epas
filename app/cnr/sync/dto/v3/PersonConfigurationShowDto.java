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

package cnr.sync.dto.v3;

import org.joda.time.LocalDate;
import org.modelmapper.ModelMapper;
import lombok.Data;
import lombok.val;
import manager.configurations.EpasParam;
import models.Configuration;
import models.PersonConfiguration;

@Data
public class PersonConfigurationShowDto {

  /**
   * Mapper condiviso e configurato una sola volta: ricrearlo a ogni chiamata ricalcolerebbe ogni
   * volta i mapping (vedi PersonShowDto).
   */
  private static final ModelMapper MODEL_MAPPER = modelMapper();

  private static ModelMapper modelMapper() {
    ModelMapper modelMapper = new ModelMapper();
    modelMapper.getConfiguration().setAmbiguityIgnored(true);
    return modelMapper;
  }

  private EpasParam epasParam;
  private String fieldValue;
  private String beginDate;
  private String endDate;
  
  public static PersonConfigurationShowDto build(PersonConfiguration personConfiguration) {
    val configurationDto = MODEL_MAPPER.map(personConfiguration, PersonConfigurationShowDto.class);
    if (personConfiguration.getEpasParam() != null) {
      configurationDto.setEpasParam(personConfiguration.getEpasParam());
    }
    return configurationDto;
  }
}
