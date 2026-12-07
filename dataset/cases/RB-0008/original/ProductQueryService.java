package com.acme.catalog;

import java.util.List;

public class ProductQueryService {
    private final ProductRepository repository;

    public ProductQueryService(ProductRepository repository) {
        this.repository = repository;
    }

    public List<ProductDto> loadProducts(List<Long> ids) {
        return repository.findAllById(ids).stream()
                .map(ProductDto::from)
                .toList();
    }

    public int countActive(List<Long> ids) {
        return (int) repository.findAllById(ids).stream().filter(Product::isActive).count();
    }
}
