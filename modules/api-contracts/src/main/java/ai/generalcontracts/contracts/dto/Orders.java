package ai.generalcontracts.contracts.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Mirrors ai.generalcontracts.startup.model.Orders (modules/contracts).
 * Shape copy only: persistence annotations (@Id, @Document) intentionally dropped.
 */
@Schema(description = "An order record")
public record Orders(
    String id,
    @NotBlank String customer,
    @NotNull @Positive Double amount,
    @NotBlank String status
) {
}
