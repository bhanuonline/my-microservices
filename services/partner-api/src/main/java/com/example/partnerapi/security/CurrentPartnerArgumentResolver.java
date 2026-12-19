package com.example.partnerapi.security;

import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Resolves {@link CurrentPartner} parameters from the JWT in the security context.
 *
 * <p>If the request is not JWT-authenticated (which the filter chain should already have
 * prevented), resolution fails with an authentication exception (401), never with a default value.
 */
public class CurrentPartnerArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentPartner.class)
                && String.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            String clientId = jwt.getToken().getClaimAsString(PartnerJwtValidators.CLIENT_ID_CLAIM);
            if (clientId != null && !clientId.isBlank()) {
                return clientId;
            }
        }
        throw new AuthenticationCredentialsNotFoundException("No partner identity in the security context");
    }
}
