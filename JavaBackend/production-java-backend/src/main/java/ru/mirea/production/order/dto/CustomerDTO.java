package ru.mirea.production.order.dto;

import jakarta.validation.constraints.*;

public record CustomerDTO(
        @NotBlank @Size(max=200) String customerName,
        @Size(max=200) String contactPerson,
        @Size(max=50) String phone,
        @Email @Size(max=254) String email) {
    public CustomerDTO {
        customerName = normalize(customerName);
        contactPerson = normalize(contactPerson);
        phone = normalize(phone);
        email = normalize(email);
    }
    private static String normalize(String s) { return s == null || s.isBlank() ? null : s.strip(); }
    @AssertTrue(message="Укажите телефон или email заказчика")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isContactProvided() { return phone != null || email != null; }
}
