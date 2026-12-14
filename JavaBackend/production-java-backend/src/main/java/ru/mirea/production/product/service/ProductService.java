package ru.mirea.production.product.service;

import ru.mirea.production.product.entity.Product;
import ru.mirea.production.product.model.ProductDetails;
import ru.mirea.production.product.entity.ProductMaterialRequirement;
import ru.mirea.production.product.entity.ProductOperation;

import java.util.List;

public interface ProductService {
    List<Product> getAllProducts();
    Product getProduct(int id);
    Product getOrderableProduct(int id);
    List<ProductDetails> getAdminProducts(boolean includeInactive);
    ProductDetails createProduct(ru.mirea.production.product.dto.ProductWriteRequest request);
    ProductDetails updateProduct(int id, ru.mirea.production.product.dto.ProductWriteRequest request);
    ProductDetails archiveProduct(int id, ru.mirea.production.product.dto.ProductVersionRequest request);
    ProductDetails replaceOperations(int id, ru.mirea.production.product.dto.ProductOperationsRequest request);
    ProductDetails getProductDetails(int productId);
    List<ProductOperation> getProductOperations(int productId);

}
