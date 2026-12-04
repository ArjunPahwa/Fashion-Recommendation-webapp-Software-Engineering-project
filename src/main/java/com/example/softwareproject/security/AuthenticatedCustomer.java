package com.example.softwareproject.security;

import com.example.softwareproject.customer.CustomerRole;

import java.util.UUID;

/** The identity carried by a verified token. */
public record AuthenticatedCustomer(UUID id, CustomerRole role) {
}
