package com.example.partnerapi.config;

import java.util.List;

/** Test bridge to the package-private check. */
public final class ProductionReadinessCheckAccess {

    private ProductionReadinessCheckAccess() {
    }

    /**
     * @param p         settings
     * @param swaggerUi Swagger UI on
     * @return violations
     */
    public static List<String> problems(PartnerApiProperties p, boolean swaggerUi) {
        return ProductionReadinessCheck.problems(p, swaggerUi);
    }
}
