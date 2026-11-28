package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.exception.ErrorCodeException;
import com.flipkart.grayskull.models.dto.rotation.EffectiveRotationPolicy;
import com.flipkart.grayskull.spi.RotationPolicySupport;
import com.flipkart.grayskull.spi.models.enums.PolicyScope;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class RotationPolicyValidatorTest {

    private static final Map<String, String> PROD = Map.of("environment", "PROD");

    private RotationPolicySupport support;
    private RotationPolicyValidator validator;

    @BeforeEach
    void setUp() {
        support = mock(RotationPolicySupport.class);
        validator = new RotationPolicyValidator(support);
    }

    @Test
    void parseScope_acceptsKnownValuesAndRejectsOthers() {
        assertEquals(PolicyScope.PROJECT, validator.parseScope("project"));
        assertInvalidValue(() -> validator.parseScope("TEAM"));
        assertInvalidValue(() -> validator.parseScope(null));
    }

    @Test
    void validateKey_checksScopeSpecificFields() {
        assertDoesNotThrow(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", PROD, null, null));
        assertDoesNotThrow(() -> validator.validateKey(PolicyScope.PROJECT, "DB", PROD, "payments", null));
        assertDoesNotThrow(() -> validator.validateKey(PolicyScope.SECRET, "DB", PROD, "payments", List.of("db")));

        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", PROD, "payments", null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.PROJECT, "DB", PROD, null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.PROJECT, "DB", PROD, "payments", List.of("db")));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.SECRET, "DB", PROD, "payments", List.of()));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.SECRET, "DB", PROD, "payments", List.of("db", "db")));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, " ", PROD, null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", Map.of(), null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", Map.of("a.b", "x"), null, null));
    }

    @Test
    void validateKey_checksMetadataKeysAndValues() {
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", null, null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", Map.of(" ", "x"), null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", Map.of("$where", "x"), null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", Map.of("environment", " "), null, null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "DB", PROD, null, List.of("db")));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.SECRET, "DB", PROD, " ", List.of("db")));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.SECRET, "DB", PROD, "payments", null));
        assertInvalidValue(() -> validator.validateKey(PolicyScope.SECRET, "DB", PROD, "payments", List.of(" ")));
    }

    @Test
    void parseState_acceptsKnownValues() {
        assertEquals(com.flipkart.grayskull.spi.models.enums.PolicyState.DISABLED, validator.parseState("disabled"));
        assertInvalidValue(() -> validator.parseState("GONE"));
    }

    @Test
    void validateEffective_skipsChecksForUnsetValues() {
        assertDoesNotThrow(() -> validator.validateEffective(effective(null, 7, null, null, null, null)));
        assertDoesNotThrow(() -> validator.validateEffective(effective(30, null, null, null, null, null)));
        assertDoesNotThrow(() -> validator.validateEffective(effective(null, null, null, null, 10, null)));
        assertDoesNotThrow(() -> validator.validateEffective(effective(null, null, true, null, null, null)));
        assertInvalidValue(() -> validator.validateEffective(effective(null, null, null, 0, null, null)));
    }

    @Test
    void validateKey_turnsSupportRejectionIntoInvalidValue() {
        doThrow(new IllegalArgumentException("unknown secret type")).when(support).validateKey(any(), anyMap());

        ErrorCodeException e = assertInvalidValue(() -> validator.validateKey(PolicyScope.GLOBAL, "X", PROD, null, null));
        assertEquals("unknown secret type", e.getReason());
    }

    @Test
    void validateFieldValues_globalMustSetEveryField() {
        RotationPolicy global = RotationPolicy.builder().scope(PolicyScope.GLOBAL).build();
        assertInvalidValue(() -> validator.validateFieldValues(global, effective(30, 7, true, 7, 10, null)));
        assertDoesNotThrow(() -> validator.validateFieldValues(global, effective(30, 7, true, 7, 10, 5)));

        RotationPolicy project = RotationPolicy.builder().scope(PolicyScope.PROJECT).build();
        assertDoesNotThrow(() -> validator.validateFieldValues(project, effective(21, null, null, null, null, null)));
        assertInvalidValue(() -> validator.validateFieldValues(project, effective(0, null, null, null, null, null)));
        assertInvalidValue(() -> validator.validateFieldValues(project, effective(null, null, null, null, null, -1)));
    }

    @Test
    void validateEffective_checksRelationsBetweenFields() {
        assertDoesNotThrow(() -> validator.validateEffective(effective(30, 7, true, 7, 10, 5)));
        assertInvalidValue(() -> validator.validateEffective(effective(7, 7, true, 7, 10, 5)));
        assertInvalidValue(() -> validator.validateEffective(effective(30, 7, true, 7, 7, 5)));
        assertInvalidValue(() -> validator.validateEffective(effective(30, 7, true, 0, 10, 5)));
        assertDoesNotThrow(() -> validator.validateEffective(effective(30, 7, false, 0, 10, 0)));
    }

    private static EffectiveRotationPolicy effective(Integer maxLifetime, Integer rotateBefore, Boolean revoke,
                                                     Integer grace, Integer preNotify, Integer upload) {
        return new EffectiveRotationPolicy(maxLifetime, rotateBefore, revoke, grace, preNotify, upload, Map.of());
    }

    private static ErrorCodeException assertInvalidValue(Executable executable) {
        ErrorCodeException e = assertThrows(ErrorCodeException.class, executable);
        assertEquals(ErrorCodeException.INVALID_VALUE, e.getErrorCode());
        return e;
    }
}
