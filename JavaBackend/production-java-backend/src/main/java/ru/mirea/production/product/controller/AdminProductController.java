package ru.mirea.production.product.controller;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import ru.mirea.production.product.dto.*;
import ru.mirea.production.product.mapper.ProductMapper;
import ru.mirea.production.product.service.ProductService;

@RestController
@RequestMapping("/api/admin/products")
public class AdminProductController {
    private final ProductService products;
    private final ProductMapper mapper;
    public AdminProductController(ProductService products, ProductMapper mapper) {
        this.products = products; this.mapper = mapper;
    }
    @GetMapping
    public List<ProductDetailResponseDTO> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return products.getAdminProducts(includeInactive).stream().map(mapper::toDetailResponse).toList();
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public ProductDetailResponseDTO create(@Valid @RequestBody ProductWriteRequest request) {
        return mapper.toDetailResponse(products.createProduct(request));
    }
    @PutMapping("/{id}")
    public ProductDetailResponseDTO update(@PathVariable int id, @Valid @RequestBody ProductWriteRequest request) {
        return mapper.toDetailResponse(products.updateProduct(id, request));
    }
    @PostMapping("/{id}/archive")
    public ProductDetailResponseDTO archive(@PathVariable int id, @Valid @RequestBody ProductVersionRequest request) {
        return mapper.toDetailResponse(products.archiveProduct(id, request));
    }
    @PutMapping("/{id}/operations")
    public ProductDetailResponseDTO operations(@PathVariable int id, @Valid @RequestBody ProductOperationsRequest request) {
        return mapper.toDetailResponse(products.replaceOperations(id, request));
    }
}
