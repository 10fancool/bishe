package com.mingliang.store.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FieldPolicyUpdateDTO(
        @NotBlank String roleCode,
        @NotBlank String accessLevel,
        @NotBlank @Size(max = 200) String reason
) {
}
