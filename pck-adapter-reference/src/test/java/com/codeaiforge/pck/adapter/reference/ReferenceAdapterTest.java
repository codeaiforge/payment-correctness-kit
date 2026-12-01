/*
 * Copyright 2026 CodeAIForge
 * SPDX-License-Identifier: Apache-2.0
 */
package com.codeaiforge.pck.adapter.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.codeaiforge.pck.core.model.IntentId;
import com.codeaiforge.pck.core.model.KeyPolicy;
import com.codeaiforge.pck.core.target.Environment;
import com.codeaiforge.pck.core.target.TargetAdapter;
import com.codeaiforge.pck.core.target.TargetConfig;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class ReferenceAdapterTest {

    static final IntentId INTENT = new IntentId(new UUID(0x4000L, 1));

    final ReferenceAdapter adapter = new ReferenceAdapter();

    @Test
    void isFoundByNameThroughServiceLoader() {
        assertThat(ServiceLoader.load(TargetAdapter.class).stream()
                        .map(p -> p.type().getName()))
                .containsExactly(ReferenceAdapter.class.getName());
    }

    @Test
    void refusesAnEndpointBeforeStartingAnything() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> adapter.start(new TargetConfig("reference", Environment.TEST, Map.of("endpoint", "x"))))
                .withMessageContaining("drop --endpoint");
    }

    @Test
    void refusesProductionBeforeAnythingElse() {
        assertThat(adapter.name()).isEqualTo("reference");
        assertThatIllegalStateException()
                .isThrownBy(() -> adapter.start(new TargetConfig("reference", Environment.PRODUCTION, Map.of())));
    }

    @Test
    void sameKeyIsSentAsIs() {
        assertThat(adapter.key(INTENT, new KeyPolicy.SameKey("k-1"))).isEqualTo("k-1");
        assertThat(adapter.key(INTENT, new KeyPolicy.SameKey("k-1"))).isEqualTo("k-1");
        assertThat(adapter.key(INTENT, new KeyPolicy.ReusedKeyDifferentPayload("k-0", INTENT)))
                .isEqualTo("k-0");
    }

    @Test
    void noKeyGetsAFreshReproducibleKeyPerAttempt() {
        String first = adapter.key(INTENT, new KeyPolicy.NoKey());
        String second = adapter.key(INTENT, new KeyPolicy.NoKey());
        assertThat(first).isNotEqualTo(second);
        ReferenceAdapter rerun = new ReferenceAdapter();
        assertThat(rerun.key(INTENT, new KeyPolicy.NoKey())).isEqualTo(first);
        assertThat(rerun.key(INTENT, new KeyPolicy.NoKey())).isEqualTo(second);
    }

    @Test
    void bypassReplacesEveryKeyUntilDisabled() {
        var bypass = adapter.idempotencyBypass().orElseThrow();
        bypass.enable();
        String a = adapter.key(INTENT, new KeyPolicy.SameKey("k-1"));
        String b = adapter.key(INTENT, new KeyPolicy.SameKey("k-1"));
        assertThat(a).isNotEqualTo("k-1").isNotEqualTo(b);
        bypass.disable();
        assertThat(adapter.key(INTENT, new KeyPolicy.SameKey("k-1"))).isEqualTo("k-1");
    }

    @Test
    void tokenIsAValidHs256Jwt() throws Exception {
        String token = LocalToken.forCustomer("CUST-1001", "secret-0123456789abcdef0123456789abcdef");
        String[] parts = token.split("\\.");
        assertThat(parts).hasSize(3);
        assertThat(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8))
                .isEqualTo("{\"sub\":\"CUST-1001\"}");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                "secret-0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] expected = mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
        assertThat(Base64.getUrlDecoder().decode(parts[2])).isEqualTo(expected);
    }
}
