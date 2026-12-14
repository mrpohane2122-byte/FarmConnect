package com.farmconnect.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {
    @Query("""
            select p from Product p
            where p.status = 'ACTIVE'
              and p.stockQuantity > 0
              and (:query is null or lower(p.name) like lower(concat('%', :query, '%')))
              and (:categoryId is null or p.categoryId = :categoryId)
            order by p.name
            """)
    List<Product> searchActive(
            @Param("query") String query,
            @Param("categoryId") UUID categoryId);
}
