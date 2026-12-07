package com.acme.catalog;

import java.util.ArrayList;
import java.util.List;

public class ProductQueryService {
    private final ProductRepository repository;

    public ProductQueryService(ProductRepository repository) {
        this.repository = repository;
    }

    public List<ProductDto> loadProducts(List<Long> ids) {
        List<ProductDto> result = new ArrayList<>();
        for (Long id : ids) {
            Product p = repository.findById(id).orElseThrow();
            result.add(ProductDto.from(p));
        }
        return result;
    }

    public int countActive(List<Long> ids) {
        return (int) repository.findAllById(ids).stream().filter(Product::isActive).count();
    }
}
