package com.flipkart.grayskull.models.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class HeartbeatRequest {

    @NotNull
    @Size(min = 1, max = 500, message = "Must contain between 1 and 500 entries")
    @Valid
    private List<HeldSecret> secrets;
}
