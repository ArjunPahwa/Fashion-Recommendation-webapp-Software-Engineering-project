package com.example.softwareproject.customer;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Increment 9: the columns behind "what are you shopping for?" and age.
 *
 * The database holds the same rules as the request, so that an import or a
 * hand-written statement cannot store what the API would refuse.
 */
class ShoppingForSchemaTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID id;

    @BeforeEach
    void insertCustomer() {
        id = UUID.randomUUID();
        jdbc.update("INSERT INTO customer (id, email, password_hash, role) VALUES (?, ?, 'x', 'CUSTOMER')",
                id, id + "@example.invalid");
    }

    @Test
    @DisplayName("A new customer has stated nothing: shopping-for and age are null")
    void bothStartNull() {
        assertNull(jdbc.queryForObject("SELECT shopping_for FROM customer WHERE id = ?", String.class, id));
        assertNull(jdbc.queryForObject("SELECT age FROM customer WHERE id = ?", Integer.class, id));
    }

    @Test
    @DisplayName("Shopping-for accepts the five index groups of the dataset")
    void theFiveGroupsAreAccepted() {
        for (String group : new String[] {"Ladieswear", "Menswear", "Divided", "Baby/Children", "Sport"}) {
            assertDoesNotThrow(() -> setShoppingFor(group), group);
        }
    }

    @Test
    @DisplayName("Shopping-for refuses anything else")
    void otherValuesAreRefused() {
        assertThrows(DataIntegrityViolationException.class, () -> setShoppingFor("Unisex"));
        assertThrows(DataIntegrityViolationException.class, () -> setShoppingFor("menswear"));
    }

    @Test
    @DisplayName("Age is 16 to 120 inclusive")
    void ageIsBounded() {
        assertDoesNotThrow(() -> setAge(16));
        assertDoesNotThrow(() -> setAge(120));
        assertThrows(DataIntegrityViolationException.class, () -> setAge(15));
        assertThrows(DataIntegrityViolationException.class, () -> setAge(121));
    }

    @Test
    @DisplayName("A product's index group may be absent, but is never blank")
    void productIndexGroupIsNeverBlank() {
        jdbc.update("DELETE FROM product WHERE id = 'schema-test'");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO product (id, name, index_group) VALUES ('schema-test', 'x', ' ')"));
    }

    private void setShoppingFor(String group) {
        jdbc.update("UPDATE customer SET shopping_for = ? WHERE id = ?", group, id);
    }

    private void setAge(int age) {
        jdbc.update("UPDATE customer SET age = ? WHERE id = ?", age, id);
    }
}
