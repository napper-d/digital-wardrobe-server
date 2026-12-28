package com.digitalwardrobe.external;

import com.digitalwardrobe.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 试穿适配层（方案 A）单元测试：本地任务号与上游错误码映射。
 */
class BailianTryOnClientTest {

    @Test
    void localTaskIdFitsColumnAndIsUnique() {
        AppProperties props = new AppProperties();
        BailianTryOnClient client = new BailianTryOnClient(props);
        String a = client.newTaskId("req-1");
        String b = client.newTaskId("req-1");
        assertTrue(a.startsWith("dw-"));
        assertTrue(a.length() <= 96);
        assertTrue(!a.equals(b));
    }

    @Test
    void quotaErrorMapsToQuotaExhausted() {
        assertEquals("QUOTA_EXHAUSTED", BailianTryOnClient.mapError(403, "AllocationQuota.FreeTierOnly.",
                "Allocation quota exceeded", "{\"code\":\"AllocationQuota.FreeTierOnly.\"}"));
        assertEquals("QUOTA_EXHAUSTED", BailianTryOnClient.mapError(400, "", "", "AllocationQuota.FreeTierOnly"));
    }

    @Test
    void upstreamErrorsMapByStatus() {
        assertEquals("TRYON_RATE_LIMITED", BailianTryOnClient.mapError(429, "Throttling", "rate limited", ""));
        assertEquals("TRYON_AUTH_FAILED", BailianTryOnClient.mapError(401, "InvalidApiKey", "bad key", ""));
        assertEquals("TRYON_AUTH_FAILED", BailianTryOnClient.mapError(403, "AccessDenied", "forbidden", ""));
        assertEquals("TRYON_UPSTREAM_ERROR", BailianTryOnClient.mapError(500, "InternalError", "oops", ""));
        assertEquals("TRYON_UPSTREAM_ERROR", BailianTryOnClient.mapError(503, "", "busy", ""));
        assertEquals("TRYON_BAD_REQUEST", BailianTryOnClient.mapError(400, "InvalidParameter", "bad", ""));
        assertEquals("TRYON_BAD_REQUEST", BailianTryOnClient.mapError(404, "NotFound", "missing", ""));
        assertEquals("TRYON_FAILED", BailianTryOnClient.mapError(0, "DataInspectionFailed", "blocked", ""));
    }

    @Test
    void devStubHooksReturnDeterministicStates() {
        AppProperties props = new AppProperties();
        props.setDevStub(true);
        BailianTryOnClient client = new BailianTryOnClient(props);
        TryOnClient.TryOnSubmit quota = new TryOnClient.TryOnSubmit("stub-quota-1", "http://x/p.jpg", java.util.List.of());
        assertEquals("FAILED", client.generate(quota).status());
        assertEquals("QUOTA_EXHAUSTED", client.generate(quota).errorCode());

        TryOnClient.TryOnSubmit fail = new TryOnClient.TryOnSubmit("stub-fail-1", "http://x/p.jpg", java.util.List.of());
        assertEquals("FAILED", client.generate(fail).status());
        assertEquals("TRYON_FAILED", client.generate(fail).errorCode());

        TryOnClient.TryOnSubmit ok = new TryOnClient.TryOnSubmit("req-ok", "http://x/p.jpg", java.util.List.of());
        TryOnClient.TryOnTaskState state = client.generate(ok);
        assertEquals("SUCCEEDED", state.status());
        assertEquals("stub://placeholder/req-ok", state.resultUrl());
    }
}
