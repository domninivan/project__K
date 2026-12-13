package ru.mirea.production.product.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import ru.mirea.production.product.dto.*;
import ru.mirea.production.product.entity.Product;
import ru.mirea.production.product.model.ProductDetails;
import ru.mirea.production.product.entity.ProductMaterialRequirement;
import ru.mirea.production.product.entity.ProductOperation;

import java.util.List;

@Mapper(componentModel = "spring")
public interface ProductMapper {

    // Для GET /api/products
    ProductResponseDTO toResponse(Product product);

    List<ProductResponseDTO> toResponses(List<Product> products);


    // Для GET /api/products/{id}
    @Mapping(source = "product.id", target = "id")
    @Mapping(source = "product.title", target = "title")
    @Mapping(source = "product.description", target = "description")
    @Mapping(source = "product.article", target = "article")
    @Mapping(source = "product.unit", target = "unit")
    @Mapping(source = "product.material", target = "material")
    @Mapping(source = "product.lengthMm", target = "lengthMm")
    @Mapping(source = "product.widthMm", target = "widthMm")
    @Mapping(source = "product.heightMm", target = "heightMm")
    @Mapping(source = "product.diameterMm", target = "diameterMm")
    @Mapping(source = "product.imageUrl", target = "imageUrl")
    @Mapping(source = "product.active", target = "active")
    @Mapping(source = "product.version", target = "version")
    @Mapping(source = "operations", target = "operations")
    @Mapping(source = "materials", target = "materials")
    ProductDetailResponseDTO toDetailResponse(ProductDetails details);


    // Вложенные операции
    ProductOperationResponseDTO toOperationResponse(
            ProductOperation operation
    );

    List<ProductOperationResponseDTO> toOperationResponses(
            List<ProductOperation> operations
    );


    // Вложенные материалы
    ProductMaterialRequirementResponseDTO toMaterialResponse(
            ProductMaterialRequirement material
    );

    List<ProductMaterialRequirementResponseDTO> toMaterialResponses(
            List<ProductMaterialRequirement> materials
    );
}
