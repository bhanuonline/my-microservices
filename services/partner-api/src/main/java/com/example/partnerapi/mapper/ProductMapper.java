package com.example.partnerapi.mapper;

import com.example.partnerapi.api.dto.CreateProductRequest;
import com.example.partnerapi.api.dto.Money;
import com.example.partnerapi.api.dto.ProductResponse;
import com.example.partnerapi.api.dto.ReplaceProductRequest;
import com.example.partnerapi.domain.Product;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;


/**
 * Compile-time generated mapping between API records and the {@link Product} entity.
 *
 * <p>The build runs MapStruct with {@code unmappedTargetPolicy=ERROR}: adding a field to the
 * entity or a DTO without deciding how it maps <b>breaks the build</b> rather than silently
 * leaving it null in responses.
 */
@Mapper
public interface ProductMapper {

    /**
     * @param product entity
     * @return client representation; {@code id} is the public UUID, never the database key
     */
    @Mapping(target = "id", source = "publicId")
    @Mapping(target = "price", expression = "java(toMoney(product))")
    ProductResponse toResponse(Product product);

    /**
     * @param request validated create request
     * @return new, unsaved entity
     */
    @Mapping(target = "priceAmount", source = "price.amount")
    @Mapping(target = "priceCurrency", source = "price.currency")
    Product toEntity(CreateProductRequest request);

    /**
     * Copies the full replacement state onto an existing entity. {@code sku} is immutable.
     *
     * @param request validated replacement state
     * @param product managed entity to update
     */
    @Mapping(target = "sku", ignore = true)
    @Mapping(target = "priceAmount", source = "price.amount")
    @Mapping(target = "priceCurrency", source = "price.currency")
    void replace(ReplaceProductRequest request, @MappingTarget Product product);

    /**
     * Current mutable state as a replace document; the base a JSON Merge Patch is applied to.
     *
     * @param product entity
     * @return its mutable state
     */
    @Mapping(target = "price", expression = "java(toMoney(product))")
    ReplaceProductRequest toReplaceRequest(Product product);

    /**
     * Normalises the stored amount (scale 4 in the database) to the currency's minor units,
     * so {@code 129999.0000 INR} is returned as {@code "129999.00"}.
     *
     * @param product entity
     * @return price as {@link Money}
     */
    default Money toMoney(Product product) {
        return Money.of(product.getPriceAmount(), product.getPriceCurrency());
    }
}
