package ru.mirea.production.product.dto;

public record ProductResponseDTO(
        Integer id, String article, String title, String unit, String description,
        String material, java.math.BigDecimal lengthMm, java.math.BigDecimal widthMm,
        java.math.BigDecimal heightMm, java.math.BigDecimal diameterMm, String imageUrl,
        boolean active, long version
) {}
