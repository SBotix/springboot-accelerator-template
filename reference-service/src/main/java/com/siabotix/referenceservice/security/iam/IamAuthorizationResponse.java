package com.siabotix.referenceservice.security.iam;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * IAM authorization response carrying endpoint permissions and optional
 * resource-level inclusion/exclusion filters.
 *
 * <p>Permission mapping:
 * <ul>
 *   <li>{@code viewOnlyAccess} → GET, HEAD</li>
 *   <li>{@code editAccess} → GET, HEAD, POST, PUT, DELETE</li>
 * </ul>
 *
 * <p>Resource filter semantics:
 * <ul>
 *   <li>{@code resource == null} → no data filtering (user sees everything)</li>
 *   <li>{@code filterType = "inclusion"} → only listed type codes are visible</li>
 *   <li>{@code filterType = "exclusion"} → listed type codes are hidden</li>
 * </ul>
 */
public record IamAuthorizationResponse(
        String userId,
        List<String> permissions,
        ResourceFilter resource
) {

    public static final String PERMISSION_VIEW = "viewOnlyAccess";
    public static final String PERMISSION_EDIT = "editAccess";

    public record ResourceFilter(
            String filterType,
            List<ResourceItem> data
    ) {
        public static final String INCLUSION = "inclusion";
        public static final String EXCLUSION = "exclusion";
    }

    public record ResourceItem(String type) {}

    public boolean hasPermission(String permission) {
        return permissions != null && permissions.contains(permission);
    }

    /**
     * Returns the set of type codes referenced in the resource filter data.
     * Returns empty set if resource or data is null.
     */
    @JsonIgnore
    public Set<String> getResourceTypeCodes() {
        if (resource == null || resource.data() == null) {
            return Collections.emptySet();
        }
        return resource.data().stream()
                .map(ResourceItem::type)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Checks whether a given type code is allowed based on the resource filter.
     * FAIL_CLOSED: returns {@code false} (deny) when the resource filter is present
     * but malformed (unknown filterType, null/empty data).
     *
     * @return true if the type code should be included in the response
     */
    public boolean isTypeAllowed(String typeCode) {
        if (resource == null) {
            return true;
        }
        if (!isResourceFilterValid()) {
            return false;
        }
        Set<String> codes = getResourceTypeCodes();
        if (ResourceFilter.INCLUSION.equalsIgnoreCase(resource.filterType())) {
            return codes.contains(typeCode);
        }
        if (ResourceFilter.EXCLUSION.equalsIgnoreCase(resource.filterType())) {
            return !codes.contains(typeCode);
        }
        return false;
    }

    /**
     * Validates that a non-null resource filter has a known filterType and
     * at least one data entry. A malformed filter is treated as FAIL_CLOSED.
     *
     * @return true if {@code resource} is null (no filter) or structurally valid
     */
    @JsonIgnore
    public boolean isResourceFilterValid() {
        if (resource == null) {
            return true;
        }
        String ft = resource.filterType();
        boolean knownType = ResourceFilter.INCLUSION.equalsIgnoreCase(ft)
                || ResourceFilter.EXCLUSION.equalsIgnoreCase(ft);
        boolean hasData = resource.data() != null && !resource.data().isEmpty();
        return knownType && hasData;
    }

    /**
     * Returns a deny-all response used when the IAM service is unreachable (FAIL_CLOSED).
     */
    public static IamAuthorizationResponse denyAll(String userId) {
        return new IamAuthorizationResponse(userId, Collections.emptyList(), null);
    }
}
