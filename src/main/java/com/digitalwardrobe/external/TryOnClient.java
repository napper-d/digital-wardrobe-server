package com.digitalwardrobe.external;

import java.util.List;

/**
 * 虚拟试穿生成客户端（对应概要设计 2.5.4 试穿适配层约定，方案 A）：
 * 上游百炼 qwen-image-2.1-turbo 为同步生成接口，没有上游任务号、任务查询接口或回调。
 * 适配层负责生成本地任务号（写入 try_on_record.external_task_id），由业务层在后台线程调用 {@link #generate}：
 * 成功返回结果图临时地址（24 小时有效，须及时下载转存），失败返回映射后的错误码；超时后不自动重提。
 */
public interface TryOnClient {

    /**
     * 生成本地适配层任务号（写入 try_on_record.external_task_id），与本地 recordId 分开保存；不调用上游。
     */
    String newTaskId(String requestId);

    /**
     * 调用上游同步生成接口（阻塞）：成功返回 status=SUCCEEDED、resultUrl；失败返回 status=FAILED、errorCode
     * （未知错误归为通用生成失败代码 TRYON_FAILED；额度不足为 QUOTA_EXHAUSTED；超时为 TRYON_TIMEOUT）。
     * 业务层在 25 秒未返回时先把记录置为“状态待确认”，本方法底层最多等待 45 秒以接收迟到结果；
     * 本方法不抛业务异常，网络、超时、上游错误均转换为 FAILED 状态返回，且不自动重试。
     */
    TryOnTaskState generate(TryOnSubmit submit);

    record Garment(String slot, String url, int itemId) {
    }

    record TryOnSubmit(String requestId, String personImageUrl, List<Garment> garments) {
    }

    record TryOnTaskState(String status, String resultUrl, String errorCode) {
    }
}
