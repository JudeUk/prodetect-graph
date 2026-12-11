package com.prodetect.backend.rules;

import jakarta.validation.constraints.NotBlank;

public record AlertStatusRequest(@NotBlank String status) {}
