package com.example.softwareproject.catalog;

public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(String productId) {
        super("No product with id " + productId);
    }
}
