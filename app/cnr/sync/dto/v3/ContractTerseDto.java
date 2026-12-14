package cnr.sync.dto.v3;

import java.time.LocalDateTime;
import org.joda.time.LocalDate;
import org.modelmapper.ModelMapper;
import lombok.Data;
import lombok.ToString;
import lombok.val;
import models.Contract;

@Data
@ToString
public class ContractTerseDto {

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

  private String number;
  private String name;
  private String surname;
  private String email;
  private String beginDate;
  private String endDate;
  private int qualification;
  
  public static ContractTerseDto build (Contract contract) {
    val contractDto = MODEL_MAPPER.map(contract, ContractTerseDto.class);
    if (contract.getPerson() != null) {
      contractDto.setNumber(contract.getPerson().getNumber());
      contractDto.setEmail(contract.getPerson().getEmail());
      contractDto.setName(contract.getPerson().getName());
      contractDto.setSurname(contract.getPerson().getSurname());
      contractDto.setQualification(contract.getPerson().getQualification().getQualification());
    }
    return contractDto;
  }
}
