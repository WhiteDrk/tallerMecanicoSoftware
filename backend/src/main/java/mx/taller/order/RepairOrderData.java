package mx.taller.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RepairOrderData {
  private RepairOrderData() {}

  public record Intake(@NotBlank @Size(max = 2000) String notes,
                       @PositiveOrZero @Max(99999999) Long mileage) {}
  public record Open(@NotNull UUID clientId, @NotNull UUID vehicleId,
                     @NotNull @Valid Intake intake) {}
  public record Correction(@NotNull @PositiveOrZero Long revision, @NotNull @Valid Intake intake) {}
  public record Assignment(@NotNull @PositiveOrZero Long revision, @NotNull UUID responsibleId) {}
  public record Handoff(@NotNull @PositiveOrZero Long revision) {}
  public enum CostType { REFACCION, MANO_DE_OBRA, OTRO }
  public record Line(@NotNull CostType type, @NotBlank @Size(max = 160) String description,
                     @NotNull @Min(1) @Max(10000) Integer quantity,
                     @NotNull @DecimalMin("0.01") @Digits(integer = 7, fraction = 2) BigDecimal unitPrice) {}
  public record IssueQuote(@NotNull @PositiveOrZero Long revision,
                           @NotBlank @Size(max = 100) String serviceType,
                           @NotNull Instant estimatedExit,
                           @NotBlank @Size(max = 2000) String specifications,
                           @NotBlank @Size(max = 2000) String vehicleCondition,
                           @NotBlank @Size(max = 2000) String actionsPerformed,
                           @NotBlank @Size(max = 2000) String diagnosis,
                           @NotEmpty @Size(max = 25) List<@NotNull @Valid Line> items) {}
  public record VehicleOption(UUID id, String vin, String plate, String label, UUID clientId, String customer) {}
  public record Option(UUID id, String name) {}
  public record Summary(UUID id, String folio, String customer, String vehicle, String plate,
                        String state, String responsible, Instant receivedAt) {}
  public record Page(List<Summary> content, boolean hasNext) {}
  public record Quote(String folio, String serviceType, Instant estimatedExit, String specifications,
                      String vehicleCondition, String actionsPerformed, String diagnosis, List<Line> items,
                      BigDecimal total, String reviewer, Instant issuedAt) {}
  public record Detail(UUID id, String folio, UUID workshopId, String workshop, UUID clientId,
                       String customer, String email, UUID vehicleId, String vin, String plate,
                       String vehicle, Intake intake, String state, long revision, Instant receivedAt,
                       UUID responsibleId, String responsible, Instant handedAt, List<UUID> photos, Quote quote) {}
  record Photo(String contentType, byte[] bytes) {}
}
