package ru.mirea.production.product.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record ProductWriteRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._/-]*") String article,
        @NotBlank @Size(max = 100) String title,
        @NotNull @Pattern(regexp = "PCS") String unit,
        @Size(max = 4000) String description,
        @Size(max = 200) String material,
        @Positive @Digits(integer = 9, fraction = 3) BigDecimal lengthMm,
        @Positive @Digits(integer = 9, fraction = 3) BigDecimal widthMm,
        @Positive @Digits(integer = 9, fraction = 3) BigDecimal heightMm,
        @Positive @Digits(integer = 9, fraction = 3) BigDecimal diameterMm,
        @Size(max = 1000) String imageUrl,
        @PositiveOrZero Long expectedVersion
) {
    public ProductWriteRequest {
        article = trim(article); title = trim(title); unit = trim(unit);
        description = trim(description); material = trim(material); imageUrl = trim(imageUrl);
    }
    private static String trim(String s) { return s == null ? null : s.trim(); }

    @AssertTrue(message = "Укажите HTTPS URL или относительный путь к изображению без переходов в родительский каталог")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isImageUrlValid() {
        if (imageUrl == null || imageUrl.isEmpty()) return true;
        try {
            var uri = new java.net.URI(imageUrl);
            if (uri.isAbsolute()) return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && uri.getUserInfo() == null;
            return imageUrl.matches("/?[A-Za-z0-9_-]+(?:/[A-Za-z0-9_.-]+)*")
                    && java.util.Arrays.stream(imageUrl.split("/")).noneMatch(p -> p.equals(".") || p.equals(".."));
        } catch (java.net.URISyntaxException ex) { return false; }
    }
}
