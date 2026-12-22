package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.configuration.KmsConfig;
import com.flipkart.grayskull.entities.ProjectEntity;
import com.flipkart.grayskull.entities.SecretDataEntity;
import com.flipkart.grayskull.exception.BadRequestException;
import com.flipkart.grayskull.exception.NotFoundException;
import com.flipkart.grayskull.mappers.SecretMapper;
import com.flipkart.grayskull.models.dto.request.RollbackSecretRequest;
import com.flipkart.grayskull.models.dto.request.SecretVersionEntry;
import com.flipkart.grayskull.models.dto.request.UpgradeSecretDataRequest;
import com.flipkart.grayskull.models.dto.request.UpdateProviderMetaRequest;
import com.flipkart.grayskull.models.dto.response.UpdateProviderMetaResponse;
import com.flipkart.grayskull.spi.MetadataValidator;
import com.flipkart.grayskull.models.dto.response.BatchGetSecretsResponse;
import com.flipkart.grayskull.models.dto.response.BatchSecretItem;
import com.flipkart.grayskull.models.dto.response.RollbackSecretResponse;
import com.flipkart.grayskull.models.dto.response.SecretDataResponse;
import com.flipkart.grayskull.service.utils.AuthnUtil;
import com.flipkart.grayskull.service.utils.SecretEncryptionUtil;
import com.flipkart.grayskull.spi.models.Secret;
import com.flipkart.grayskull.spi.models.SecretData;
import com.flipkart.grayskull.spi.models.enums.LifecycleState;
import com.flipkart.grayskull.spi.repositories.ProjectRepository;
import com.flipkart.grayskull.spi.repositories.SecretDataRepository;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("SecretServiceImpl Unit Tests")
class SecretServiceImplTest {

    private final SecretRepository secretRepository = mock();
    private final SecretDataRepository secretDataRepository = mock();
    private final SecretMapper secretMapper = mock();
    private final SecretEncryptionUtil secretEncryptionUtil = mock();
    private final KmsConfig kmsConfig = mock();
    private final ProjectRepository projectRepository = mock();
    private final AuthnUtil authnUtil = mock();
    private final MetadataValidator metadataValidator = mock();
    private final List<MetadataValidator> metadataValidators = List.of(metadataValidator);

    private final SecretServiceImpl secretService = new SecretServiceImpl(secretRepository, secretDataRepository, secretMapper, secretEncryptionUtil, kmsConfig, projectRepository, authnUtil, metadataValidators);

    @Test
    @DisplayName("destroySecret should throw NotFoundException when secret does not exist")
    void destroySecret_shouldThrowNotFound_whenSecretMissing() {
        when(secretRepository.findByProjectIdAndName("project", "secret")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> secretService.destroySecret("project", "secret"))
                .isInstanceOf(NotFoundException.class);

        verify(secretRepository, never()).delete(any());
    }

    @Test
    @DisplayName("destroySecret should throw BadRequestException when secret is not DISABLED")
    void destroySecret_shouldThrowBadRequest_whenSecretNotDisabled() {
        Secret secret = new Secret();
        secret.setState(LifecycleState.ACTIVE);
        when(secretRepository.findByProjectIdAndName("project", "secret")).thenReturn(Optional.of(secret));

        assertThatThrownBy(() -> secretService.destroySecret("project", "secret"))
                .isInstanceOf(BadRequestException.class);

        verify(secretRepository, never()).delete(any());
    }

    @Test
    @DisplayName("destroySecret should delete secret when state is DISABLED")
    void destroySecret_shouldDelete_whenSecretDisabled() {
        Secret secret = new Secret();
        secret.setState(LifecycleState.DISABLED);
        when(secretRepository.findByProjectIdAndName("project", "secret")).thenReturn(Optional.of(secret));

        secretService.destroySecret("project", "secret");

        verify(secretRepository).delete(secret);
    }

    @Nested
    @DisplayName("batchGetSecrets")
    class BatchGetSecretsTest {

        @Test
        @DisplayName("Should return empty list when all secrets are up-to-date")
        void shouldReturnEmpty_whenAllSecretsUpToDate() {
            Secret secret = Secret.builder()
                    .id("s1").projectId("proj").name("db-pass").currentDataVersion(3).build();
            when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("db-pass"))))
                    .thenReturn(List.of(secret));

            BatchGetSecretsResponse response = secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "db-pass", 3)
            ));

            assertThat(response.getUpdatedCount()).isZero();
            assertThat(response.getUpdatedSecrets()).isEmpty();
            verify(secretDataRepository, never()).getBySecretIdAndDataVersion(any(), anyLong());
        }

        @Test
        @DisplayName("Should return updated secret when version has changed")
        void shouldReturnUpdatedSecret_whenVersionChanged() {
            Secret secret = Secret.builder()
                    .id("s1").projectId("proj").name("db-pass").currentDataVersion(5).build();
            SecretData secretData = SecretData.builder().secretId("s1").dataVersion(5).build();
            BatchSecretItem mapped = BatchSecretItem.builder()
                    .projectId("proj").secretName("db-pass")
                    .dataVersion(5).publicPart("pub").privatePart("priv").build();

            when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("db-pass"))))
                    .thenReturn(List.of(secret));
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 5L))
                    .thenReturn(Optional.of(secretData));
            when(secretMapper.toBatchSecretItem(secret, secretData)).thenReturn(mapped);

            BatchGetSecretsResponse response = secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "db-pass", 2)
            ));

            assertThat(response.getUpdatedCount()).isEqualTo(1);
            assertThat(response.getUpdatedSecrets()).hasSize(1);
            assertThat(response.getUpdatedSecrets().get(0).getProjectId()).isEqualTo("proj");
            assertThat(response.getUpdatedSecrets().get(0).getSecretName()).isEqualTo("db-pass");
            assertThat(response.getUpdatedSecrets().get(0).getDataVersion()).isEqualTo(5);
            assertThat(response.getUpdatedSecrets().get(0).getPublicPart()).isEqualTo("pub");
            assertThat(response.getUpdatedSecrets().get(0).getPrivatePart()).isEqualTo("priv");
            verify(secretEncryptionUtil).decryptSecretData(secretData);
        }

        @Test
        @DisplayName("Should always return the current value when lastKnownVersion is null")
        void shouldReturnLatest_whenLastKnownVersionIsNull() {
            Secret secret = Secret.builder()
                    .id("s1").projectId("proj").name("db-pass").currentDataVersion(7).build();
            SecretData secretData = SecretData.builder().secretId("s1").dataVersion(7).build();
            BatchSecretItem mapped = BatchSecretItem.builder()
                    .projectId("proj").secretName("db-pass").dataVersion(7).build();

            when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("db-pass"))))
                    .thenReturn(List.of(secret));
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 7L))
                    .thenReturn(Optional.of(secretData));
            when(secretMapper.toBatchSecretItem(secret, secretData)).thenReturn(mapped);

            BatchGetSecretsResponse response = secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "db-pass", null)
            ));

            assertThat(response.getUpdatedCount()).isEqualTo(1);
            assertThat(response.getUpdatedSecrets().get(0).getDataVersion()).isEqualTo(7);
        }

        @Test
        @DisplayName("Should fail-fast with NotFoundException when a requested secret is missing")
        void shouldThrowNotFound_whenSecretMissingFromBulkFetch() {
            when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("missing"))))
                    .thenReturn(List.of());

            assertThatThrownBy(() -> secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "missing", 0)
            )))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessageContaining("missing");

            verify(secretDataRepository, never()).getBySecretIdAndDataVersion(any(), anyLong());
        }

        @Test
        @DisplayName("Should fail-fast when duplicate entries shrink the map below request size")
        void shouldThrowNotFound_whenDuplicateEntriesLeaveFewerUniqueSecretsThanRequests() {
            Secret secret = Secret.builder()
                    .id("s1").projectId("proj").name("same").currentDataVersion(1).build();
            when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("same", "same"))))
                    .thenReturn(List.of(secret));

            assertThatThrownBy(() -> secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "same", 1),
                    new SecretVersionEntry("proj", "same", 1)
            )))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessageContaining("<unknown>");

            verify(secretDataRepository, never()).getBySecretIdAndDataVersion(any(), anyLong());
        }

        @Test
        @DisplayName("Should fail-fast with NotFoundException when secret data is missing for a changed secret")
        void shouldThrowNotFound_whenSecretDataMissing() {
            Secret secret = Secret.builder()
                    .id("s1").projectId("proj").name("db-pass").currentDataVersion(5).build();

            when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("db-pass"))))
                    .thenReturn(List.of(secret));
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 5L))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "db-pass", 2)
            )))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessageContaining("s1");
        }

        @Test
        @DisplayName("Should perform a single bulk metadata query across projects")
        void shouldFetchAllSecrets_inSingleQuery() {
            Secret secretA = Secret.builder()
                    .id("sa").projectId("proj-a").name("key-1").currentDataVersion(1).build();
            Secret secretB = Secret.builder()
                    .id("sb").projectId("proj-b").name("key-2").currentDataVersion(4).build();
            SecretData dataB = SecretData.builder().secretId("sb").dataVersion(4).build();
            BatchSecretItem mappedB = BatchSecretItem.builder()
                    .projectId("proj-b").secretName("key-2").dataVersion(4).build();

            Map<String, List<String>> expectedKeys = Map.of(
                    "proj-a", List.of("key-1"),
                    "proj-b", List.of("key-2"));
            when(secretRepository.findActiveByProjectAndNames(expectedKeys))
                    .thenReturn(List.of(secretA, secretB));
            when(secretDataRepository.getBySecretIdAndDataVersion("sb", 4L))
                    .thenReturn(Optional.of(dataB));
            when(secretMapper.toBatchSecretItem(secretB, dataB)).thenReturn(mappedB);

            BatchGetSecretsResponse response = secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj-a", "key-1", 1),
                    new SecretVersionEntry("proj-b", "key-2", 2)
            ));

            assertThat(response.getUpdatedCount()).isEqualTo(1);
            assertThat(response.getUpdatedSecrets().get(0).getProjectId()).isEqualTo("proj-b");

            verify(secretRepository, times(1)).findActiveByProjectAndNames(any());
            // Unchanged secret must not cause any SecretData lookup.
            verify(secretDataRepository, never()).getBySecretIdAndDataVersion(eq("sa"), anyLong());
        }

        @Test
        @DisplayName("Should skip decryption for unchanged secrets in a mixed batch")
        void shouldSkipDecryption_forUnchangedSecrets() {
            Secret unchanged = Secret.builder()
                    .id("s1").projectId("proj").name("stable").currentDataVersion(3).build();
            Secret changed = Secret.builder()
                    .id("s2").projectId("proj").name("rotated").currentDataVersion(7).build();
            SecretData changedData = SecretData.builder().secretId("s2").dataVersion(7).build();
            BatchSecretItem mappedChanged = BatchSecretItem.builder()
                    .projectId("proj").secretName("rotated").dataVersion(7).build();

            when(secretRepository.findActiveByProjectAndNames(anyMap()))
                    .thenReturn(List.of(unchanged, changed));
            when(secretDataRepository.getBySecretIdAndDataVersion("s2", 7L))
                    .thenReturn(Optional.of(changedData));
            when(secretMapper.toBatchSecretItem(changed, changedData)).thenReturn(mappedChanged);

            BatchGetSecretsResponse response = secretService.batchGetSecrets(List.of(
                    new SecretVersionEntry("proj", "stable", 3),
                    new SecretVersionEntry("proj", "rotated", 4)
            ));

            assertThat(response.getUpdatedCount()).isEqualTo(1);
            assertThat(response.getUpdatedSecrets().get(0).getSecretName()).isEqualTo("rotated");

            verify(secretEncryptionUtil).decryptSecretData(changedData);
            verify(secretEncryptionUtil, times(1)).decryptSecretData(any());
            verify(secretDataRepository, never()).getBySecretIdAndDataVersion(eq("s1"), anyLong());
        }
    }

    @Nested
    @DisplayName("rollbackSecret")
    class RollbackSecretTest {

        private Secret activeSecret(String provider, int currentVersion) {
            Secret secret = Secret.builder().id("s1").projectId("proj").name("db-pass")
                    .provider(provider).currentDataVersion(currentVersion).state(LifecycleState.ACTIVE).build();
            when(secretRepository.findByProjectIdAndNameAndState("proj", "db-pass", LifecycleState.ACTIVE))
                    .thenReturn(Optional.of(secret));
            return secret;
        }

        @Test
        @DisplayName("Should repoint currentDataVersion without touching secret data")
        void shouldRollback() {
            Secret secret = activeSecret("SELF", 3);
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 2L))
                    .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(2).build()));
            when(authnUtil.getCurrentUsername()).thenReturn("admin");

            RollbackSecretResponse response = secretService.rollbackSecret("proj", "db-pass", new RollbackSecretRequest(2));

            assertThat(response).isEqualTo(new RollbackSecretResponse("db-pass", 3, 2));
            assertThat(secret.getCurrentDataVersion()).isEqualTo(2);
            assertThat(secret.getUpdatedBy()).isEqualTo("admin");
            verify(secretRepository).save(secret);
            verify(secretDataRepository, never()).save(any());
        }

        @Test
        @DisplayName("Should roll back to the previous version when targetVersion is omitted")
        void shouldDefaultToPreviousVersion() {
            Secret secret = activeSecret("SELF", 3);
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 2L))
                    .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(2).build()));
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 1L))
                    .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(1).build()));

            assertThat(secretService.rollbackSecret("proj", "db-pass", new RollbackSecretRequest(null)))
                    .isEqualTo(new RollbackSecretResponse("db-pass", 3, 2));
            assertThat(secretService.rollbackSecret("proj", "db-pass", null).getCurrentVersion()).isEqualTo(1);
            assertThat(secret.getCurrentDataVersion()).isEqualTo(1);
        }

        @Test
        @DisplayName("Should return 400 when targetVersion is omitted and the secret is on version 1")
        void shouldRejectDefaultRollbackFromFirstVersion() {
            activeSecret("SELF", 1);

            assertThatThrownBy(() -> secretService.rollbackSecret("proj", "db-pass", new RollbackSecretRequest(null)))
                    .isInstanceOf(BadRequestException.class);
            verify(secretRepository, never()).save(any());
        }

        @Test
        @DisplayName("Should return 400 when target is not lower than current")
        void shouldRejectTargetNotLowerThanCurrent() {
            activeSecret("SELF", 3);

            assertThatThrownBy(() -> secretService.rollbackSecret("proj", "db-pass", new RollbackSecretRequest(3)))
                    .isInstanceOf(BadRequestException.class);
            verify(secretRepository, never()).save(any());
        }

        @Test
        @DisplayName("Should return 404 when target version does not exist")
        void shouldRejectMissingTargetVersion() {
            activeSecret("SELF", 3);
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> secretService.rollbackSecret("proj", "db-pass", new RollbackSecretRequest(1)))
                    .isInstanceOf(NotFoundException.class);
            verify(secretRepository, never()).save(any());
        }

        @Test
        @DisplayName("Should propagate optimistic-lock conflicts")
        void shouldPropagateOptimisticLockFailure() {
            Secret secret = activeSecret("SELF", 3);
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 2L))
                    .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(2).build()));
            when(secretRepository.save(secret)).thenThrow(new OptimisticLockingFailureException("conflict"));

            assertThatThrownBy(() -> secretService.rollbackSecret("proj", "db-pass", new RollbackSecretRequest(2)))
                    .isInstanceOf(OptimisticLockingFailureException.class);
        }
    }

    @Test
    @DisplayName("upgradeSecretData should use highestExistingVersion + 1 after a rollback")
    void upgradeSecretData_shouldSkipPastHighestVersion() {
        Secret secret = Secret.builder().id("s1").projectId("proj").name("db-pass")
                .currentDataVersion(2).state(LifecycleState.ACTIVE).build();
        when(secretRepository.findByProjectIdAndNameAndState("proj", "db-pass", LifecycleState.ACTIVE))
                .thenReturn(Optional.of(secret));
        when(projectRepository.findById("proj")).thenReturn(Optional.of(
                ProjectEntity.builder().id("proj").kmsKeyId("k").build()));
        when(secretDataRepository.getLatestBySecretId("s1"))
                .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(3).build()));
        UpgradeSecretDataRequest request = new UpgradeSecretDataRequest("pub", "priv");
        when(secretMapper.upgradeRequestToSecretData(request, secret, 4)).thenReturn(SecretDataEntity.builder().build());

        assertThat(secretService.upgradeSecretData("proj", "db-pass", request).getDataVersion()).isEqualTo(4);
        assertThat(secret.getCurrentDataVersion()).isEqualTo(4);
    }

    @Test
    @DisplayName("batchGetSecrets should return the rolled-back value to clients holding a newer version")
    void batchGetSecrets_shouldReturnRolledBackVersion() {
        Secret secret = Secret.builder().id("s1").projectId("proj").name("db-pass").currentDataVersion(2).build();
        SecretData secretData = SecretData.builder().secretId("s1").dataVersion(2).build();
        when(secretRepository.findActiveByProjectAndNames(Map.of("proj", List.of("db-pass")))).thenReturn(List.of(secret));
        when(secretDataRepository.getBySecretIdAndDataVersion("s1", 2L)).thenReturn(Optional.of(secretData));
        when(secretMapper.toBatchSecretItem(secret, secretData))
                .thenReturn(BatchSecretItem.builder().projectId("proj").secretName("db-pass").dataVersion(2).build());

        BatchGetSecretsResponse response = secretService.batchGetSecrets(List.of(new SecretVersionEntry("proj", "db-pass", 3)));

        assertThat(response.getUpdatedCount()).isEqualTo(1);
        assertThat(response.getUpdatedSecrets().get(0).getDataVersion()).isEqualTo(2);
    }

    @Nested
    @DisplayName("updateProviderMeta")
    class UpdateProviderMetaTests {

        private Secret activeSecret(Map<String, Object> providerMeta) {
            return Secret.builder().id("s1").projectId("p").name("n").provider("prov")
                    .providerMeta(providerMeta).metadataVersion(2).build();
        }

        @Test
        @DisplayName("merges fields, removes null keys, validates merged map and bumps metadataVersion")
        void mergesValidatesAndBumpsVersion() {
            Map<String, Object> existing = Map.of("rotateUrl", "https://old/rotate", "revokeUrl", "https://old/revoke", "team", "t1", "type", "API_KEY");
            Secret secret = activeSecret(existing);
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.of(secret));
            when(secretRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(authnUtil.getCurrentUsername()).thenReturn("admin");

            Map<String, Object> patch = new HashMap<>();
            patch.put("rotateUrl", "https://new/rotate");
            patch.put("team", null);
            UpdateProviderMetaResponse response = secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(patch));

            Map<String, Object> expected = Map.of("rotateUrl", "https://new/rotate", "revokeUrl", "https://old/revoke", "type", "API_KEY");
            verify(metadataValidator).validateMetadata("prov", expected);
            assertThat(response.getProviderMeta()).isEqualTo(expected);
            assertThat(response.getMetadataVersion()).isEqualTo(3);
            assertThat(response.getUpdatedBy()).isEqualTo("admin");
            assertThat(secret.getProviderMeta()).isEqualTo(expected);
        }

        @Test
        @DisplayName("treats missing providerMeta and metadataVersion on legacy secrets as empty and 0")
        void legacySecretWithoutMetadata_startsFromEmpty() {
            Secret secret = Secret.builder().id("s1").projectId("p").name("n").provider("prov").build();
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.of(secret));
            when(secretRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateProviderMetaResponse response = secretService.updateProviderMeta("p", "n",
                    new UpdateProviderMetaRequest(Map.of("team", "t1")));

            assertThat(response.getProviderMeta()).isEqualTo(Map.of("team", "t1"));
            assertThat(response.getMetadataVersion()).isEqualTo(1);
        }

        private Secret secretWithType(String type, Integer currentVersion) {
            return Secret.builder().id("s1").projectId("p").name("n").provider("SELF")
                    .providerMeta(Map.of("type", type)).metadataVersion(1).currentDataVersion(currentVersion).build();
        }

        @Test
        @DisplayName("rejects a change to a type needing a public part when the current version has none")
        void tighteningTypeWithoutPublicPart_isRejected() {
            Secret secret = secretWithType("OTHERS", 2);
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.of(secret));
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 2L))
                    .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(2).publicPart(" ").build()));

            assertThatThrownBy(() -> secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(Map.of("type", "KEY_PAIR"))))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("requires a public part");
            verify(secretRepository, never()).save(any());
        }

        @Test
        @DisplayName("allows a change to a type needing a public part when the current version has one")
        void tighteningTypeWithPublicPart_isAllowed() {
            Secret secret = secretWithType("OTHERS", 2);
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.of(secret));
            when(secretRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(secretDataRepository.getBySecretIdAndDataVersion("s1", 2L))
                    .thenReturn(Optional.of(SecretData.builder().secretId("s1").dataVersion(2).publicPart("pub").build()));

            assertThat(secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(Map.of("type", "DB_CREDENTIALS")))
                    .getProviderMeta()).containsEntry("type", "DB_CREDENTIALS");
        }

        @Test
        @DisplayName("relaxing the type, or leaving it unchanged, skips the public part check")
        void relaxingOrUnchangedType_skipsCheck() {
            Secret secret = secretWithType("KEY_PAIR", 2);
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.of(secret));
            when(secretRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(Map.of("type", "OTHERS")));
            secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(Map.of("team", "x")));

            verify(secretDataRepository, never()).getBySecretIdAndDataVersion(any(), anyLong());
        }

        @Test
        @DisplayName("does not save when validation fails")
        void validationFailure_doesNotSave() {
            Secret secret = activeSecret(Map.of("rotateUrl", "https://old/rotate"));
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.of(secret));
            doThrow(new BadRequestException("invalid url")).when(metadataValidator).validateMetadata(any(), anyMap());

            assertThatThrownBy(() -> secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(Map.of("rotateUrl", "bad"))))
                    .isInstanceOf(BadRequestException.class);
            verify(secretRepository, never()).save(any());
            assertThat(secret.getMetadataVersion()).isEqualTo(2);
        }

        @Test
        @DisplayName("throws 404 when secret is not active")
        void notActive_throwsNotFound() {
            when(secretRepository.findByProjectIdAndNameAndState("p", "n", LifecycleState.ACTIVE)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> secretService.updateProviderMeta("p", "n", new UpdateProviderMetaRequest(Map.of("k", "v"))))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("404");
            verify(secretRepository, never()).save(any());
        }
    }
}
