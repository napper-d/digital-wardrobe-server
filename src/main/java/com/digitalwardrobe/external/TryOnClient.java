package com.digitalwardrobe.external;

import java.util.List;

/**
 * 虚拟试穿生成客户端（对应概要设计 2.5.4 的试穿适配契约）：
 * 提交任务返回外部任务号，按原请求号/任务号查询任务状态，超时不自动重新提交。
 */
public interface TryOnClient {

    /**
     * 提交试穿任务，返回外部任务号。
     */
    String submit(TryOnSubmit submit);

    /**
     * 查询任务状态：PENDING / RUNNING / SUCCEEDED / FAILED。
     */
    TryOnTaskState query(String requestId, String externalTaskId);

    record Garment(String slot, String url, int itemId) {
    }

    record TryOnSubmit(String requestId, String personImageUrl, List<Garment> garments) {
    }

    record TryOnTaskState(String status, String resultUrl, String errorCode) {
    }

    class TryOnException extends RuntimeException {
        private final boolean timeout;
        private final String errorCode;

        public TryOnException(boolean timeout, String errorCode, String message) {
            super(message);
            this.timeout = timeout;
            this.errorCode = errorCode;
        }

        public boolean isTimeout() {
            return timeout;
        }

        public String getErrorCode() {
            return errorCode;
        }
    }
}
