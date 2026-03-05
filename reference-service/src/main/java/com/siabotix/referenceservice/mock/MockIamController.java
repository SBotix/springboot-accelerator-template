package com.siabotix.referenceservice.mock;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.siabotix.referenceservice.security.iam.IamAuthorizationResponse;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

/**
 * Mock IAM Authorization endpoint for local development and testing.
 *
 * <p>Active only on {@code local} and {@code dev} profiles. In production,
 * {@code security.iam.base-url} points to the real IAM service.
 *
 * <p>User data is loaded from an external JSON file configured via
 * {@code mock.iam.data-file} in {@code application-local.yaml}.
 * Edit the JSON file and restart to change mock user permissions.
 *
 * <p>When real IAM is integrated: delete {@code config/mock/} folder,
 * remove {@code mock.*} config from {@code application-local.yaml},
 * and delete this class.
 */
@RestController
@RequestMapping("/mock/iam")
@Profile({"local", "dev"})
public class MockIamController {

    private static final Logger log = LoggerFactory.getLogger(MockIamController.class);
    private static final String DEFAULT_KEY = "_default";

    private final ObjectMapper objectMapper;
    private final String dataFilePath;

    private Map<String, IamUserEntry> users = Collections.emptyMap();

    public MockIamController(ObjectMapper objectMapper,
                             @Value("${mock.iam.data-file}") String dataFilePath) {
        this.objectMapper = objectMapper;
        this.dataFilePath = dataFilePath;
    }

    @PostConstruct
    void loadMockData() throws IOException {
        Path path = Path.of(dataFilePath);
        if (!Files.exists(path)) {
            log.error("Mock IAM data file not found: {} — all users will be denied", path.toAbsolutePath());
            return;
        }
        JsonNode root = objectMapper.readTree(Files.readString(path));
        JsonNode usersNode = root.get("users");
        if (usersNode == null) {
            log.error("Mock IAM data file missing 'users' key: {}", path.toAbsolutePath());
            return;
        }
        users = objectMapper.convertValue(usersNode, new TypeReference<>() {});
        log.info("Loaded {} mock IAM user(s) from {}", users.size(), path.toAbsolutePath());
    }

    @GetMapping("/authorize")
    public IamAuthorizationResponse authorize(@RequestParam("email") String email) {
        log.debug("Mock IAM authorize called for email={}", email);

        IamUserEntry entry = users.getOrDefault(email, users.get(DEFAULT_KEY));
        if (entry == null) {
            log.warn("No mock IAM entry for email={} and no _default — returning deny-all", email);
            return IamAuthorizationResponse.denyAll(email);
        }

        return new IamAuthorizationResponse(email, entry.permissions(), entry.resource());
    }

    /**
     * Mirrors the permission + resource structure from the JSON file.
     * Jackson deserializes each user entry into this record.
     */
    record IamUserEntry(
            java.util.List<String> permissions,
            IamAuthorizationResponse.ResourceFilter resource
    ) {}
}
