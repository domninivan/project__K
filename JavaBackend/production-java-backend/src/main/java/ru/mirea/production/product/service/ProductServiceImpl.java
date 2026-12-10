package ru.mirea.production.product.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.mirea.production.product.dao.ProductDAO;
import ru.mirea.production.product.dao.ProductMaterialRequirementDAO;
import ru.mirea.production.product.dao.ProductOperationDAO;
import ru.mirea.production.product.entity.Product;
import ru.mirea.production.product.model.ProductDetails;
import ru.mirea.production.product.entity.ProductMaterialRequirement;
import ru.mirea.production.product.entity.ProductOperation;
import ru.mirea.production.product.exception.ProductNotFoundException;

import java.util.*;
import ru.mirea.production.product.dto.*;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Validator;

@Service
public class ProductServiceImpl implements ProductService{

    @Autowired
    private ProductDAO productDAO;

    @Autowired
    private Validator validator;

    @Autowired
    private ProductOperationDAO productOperationDAO;

    @Autowired
    private ProductMaterialRequirementDAO productMaterialRequirementDAO;


    private void requireProduct(Product product, int productId){
        if (product == null){
            throw new ProductNotFoundException("Деталь с ID = " + productId + " не найдена!");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Product> getAllProducts() {
        return productDAO.getAllProducts();
    }

    @Override
    @Transactional(readOnly = true)
    public Product getProduct(int id) {
        Product product = productDAO.getProduct(id);
        requireProduct(product, id);
        return product;
    }

    @Override
    @Transactional(readOnly = true)
    public ProductDetails getProductDetails(int productId) {
        Product product = getProduct(productId);
        List<ProductOperation> operations =
                productOperationDAO.getProductOperationByProductId(productId);
        List<ProductMaterialRequirement> materials =
                productMaterialRequirementDAO.getProductMaterialRequirementsByProductId(productId);
        return new ProductDetails(product, operations, materials);
    }

    @Override
    @Transactional
    public List<ProductOperation> getProductOperations(int productId){
        lock(productId);
        return productOperationDAO.getProductOperationByProductId(productId);
    }

    @Override @Transactional
    public Product getOrderableProduct(int id) {
        Product product = lock(id);
        if (!product.isActive()) throw conflict("Деталь находится в архиве и недоступна для нового заказа");
        return product;
    }

    @Override @Transactional(readOnly = true)
    public List<ProductDetails> getAdminProducts(boolean includeInactive) {
        CurrentActor.require(Role.ADMIN);
        return productDAO.getProducts(includeInactive).stream().map(p -> getProductDetails(p.getId())).toList();
    }

    @Override @Transactional
    public ProductDetails createProduct(ProductWriteRequest request) {
        CurrentActor.require(Role.ADMIN);
        validate(request);
        if (request.expectedVersion() != null) throw badRequest("При создании expectedVersion не передаётся");
        Product product = new Product();
        apply(product, request);
        productDAO.checkUnique(product);
        productDAO.save(product);
        productDAO.flush();
        return getProductDetails(product.getId());
    }

    @Override @Transactional
    public ProductDetails updateProduct(int id, ProductWriteRequest request) {
        CurrentActor.require(Role.ADMIN);
        validate(request);
        Product product = lock(id);
        checkVersion(product, request.expectedVersion());
        apply(product, request);
        productDAO.checkUnique(product);
        changed(product);
        return getProductDetails(id);
    }

    @Override @Transactional
    public ProductDetails archiveProduct(int id, ProductVersionRequest request) {
        CurrentActor.require(Role.ADMIN);
        validate(request);
        Product product = lock(id);
        checkVersion(product, request.expectedVersion());
        if (product.isActive()) { product.setActive(false); changed(product); }
        return getProductDetails(id);
    }

    @Override @Transactional
    public ProductDetails replaceOperations(int id, ProductOperationsRequest request) {
        CurrentActor.require(Role.ADMIN);
        validate(request);
        Product product = lock(id);
        checkVersion(product, request.expectedVersion());
        List<ProductOperation> existing = productOperationDAO.getProductOperationByProductId(id);
        Map<Integer, ProductOperation> byId = new HashMap<>();
        existing.forEach(op -> byId.put(op.getId(), op));
        Set<Integer> ids = new HashSet<>();
        Set<Integer> sequences = new HashSet<>();
        for (var op : request.operations()) {
            if (!sequences.add(op.sequenceNumber()) || op.sequenceNumber() > request.operations().size())
                throw badRequest("Номера операций должны образовывать последовательность 1..N без повторов");
            if (op.id() != null && (!ids.add(op.id()) || !byId.containsKey(op.id())))
                throw badRequest("ID операции повторяется или не принадлежит этой детали");
        }
        // Validate the entire request before mutating anything. Deferred uniqueness permits swaps.
        productOperationDAO.deferSequenceConstraint();
        for (var op : existing) if (!ids.contains(op.getId())) productOperationDAO.delete(op);
        for (var value : request.operations()) {
            ProductOperation operation = value.id() == null ? new ProductOperation() : byId.get(value.id());
            operation.setProduct(product);
            operation.setSequenceNumber(value.sequenceNumber());
            operation.setOperationType(value.operationType());
            operation.setTimePerUnitSeconds(value.timePerUnitSeconds());
            if (value.id() == null) productOperationDAO.save(operation);
        }
        changed(product);
        return getProductDetails(id);
    }

    private Product lock(int id) {
        Product product = productDAO.lockProduct(id);
        requireProduct(product, id);
        return product;
    }
    private void checkVersion(Product product, Long expected) {
        if (expected == null) throw badRequest("Для изменения требуется expectedVersion");
        if (product.getVersion() != expected) throw conflict("Деталь уже изменена. Обновите карточку и повторите действие");
    }
    private void changed(Product product) {
        // Every catalogue writer locks the parent row, so fields and route share one revision.
        product.setVersion(Math.addExact(product.getVersion(), 1));
        productDAO.flush();
    }
    private void validate(Object request) {
        if (request == null || !validator.validate(request).isEmpty()) throw badRequest("Проверьте поля запроса");
    }
    private void apply(Product p, ProductWriteRequest r) {
        p.setArticle(r.article()); p.setTitle(r.title()); p.setUnit(r.unit());
        p.setDescription(r.description()); p.setMaterial(r.material());
        p.setLengthMm(r.lengthMm()); p.setWidthMm(r.widthMm());
        p.setHeightMm(r.heightMm()); p.setDiameterMm(r.diameterMm());
        p.setImageUrl(r.imageUrl() == null || r.imageUrl().isEmpty() ? null : r.imageUrl());
    }
    private ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private ResponseStatusException badRequest(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
