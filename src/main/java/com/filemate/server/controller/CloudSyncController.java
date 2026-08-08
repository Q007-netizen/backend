package com.filemate.server.controller;

import com.filemate.server.domain.dto.BaselineCompleteDTO;
import com.filemate.server.domain.dto.BaselineCategoriesDTO;
import com.filemate.server.domain.dto.BaselineFilesDTO;
import com.filemate.server.domain.dto.BaselineStartDTO;
import com.filemate.server.domain.dto.DeviceRegistrationDTO;
import com.filemate.server.domain.dto.SyncChangesDTO;
import com.filemate.server.domain.vo.ApiEnvelope;
import com.filemate.server.domain.vo.BaselineBatchVO;
import com.filemate.server.domain.vo.DeviceSyncStateVO;
import com.filemate.server.domain.vo.SyncChangesVO;
import com.filemate.server.service.ICloudIncrementalSyncService;
import com.filemate.server.service.ICloudSyncService;
import com.filemate.server.utils.RequestContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Android 本地 Room 索引与云端元数据索引的同步入口。
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CloudSyncController {
    private final ICloudSyncService cloudSyncService;
    private final ICloudIncrementalSyncService incrementalSyncService;

    /**
     * 注册设备。
     */
    @PostMapping("/devices")
    public ApiEnvelope<DeviceSyncStateVO> register(
            @Valid @RequestBody DeviceRegistrationDTO request,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                cloudSyncService.registerDevice(request, principalId(auth), principalType(auth)),
                RequestContext.getRequestId()
        );
    }

    /**
     * 获取设备的同步状态。
     */
    @GetMapping("/devices/{deviceId}/sync-state")
    public ApiEnvelope<DeviceSyncStateVO> state(
            @PathVariable String deviceId,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                cloudSyncService.getSyncState(deviceId, principalId(auth), principalType(auth)),
                RequestContext.getRequestId()
        );
    }

    /**
     * 开始 Baseline 同步。
     */
    @PostMapping("/sync/baseline/start")
    public ApiEnvelope<DeviceSyncStateVO> start(
            @Valid @RequestBody BaselineStartDTO request,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                cloudSyncService.startBaseline(request, principalId(auth), principalType(auth)),
                RequestContext.getRequestId()
        );
    }

    @PostMapping("/sync/baseline/files")
    public ApiEnvelope<BaselineBatchVO> files(
            @Valid @RequestBody BaselineFilesDTO request,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                cloudSyncService.uploadBaselineFiles(request, principalId(auth), principalType(auth)),
                RequestContext.getRequestId()
        );
    }

    @PostMapping("/sync/baseline/categories")
    public ApiEnvelope<BaselineBatchVO> categories(
            @Valid @RequestBody BaselineCategoriesDTO request,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                cloudSyncService.uploadBaselineCategories(request, principalId(auth), principalType(auth)),
                RequestContext.getRequestId()
        );
    }

    @PostMapping("/sync/baseline/complete")
    public ApiEnvelope<DeviceSyncStateVO> complete(
            @Valid @RequestBody BaselineCompleteDTO request,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                cloudSyncService.completeBaseline(request, principalId(auth), principalType(auth)),
                RequestContext.getRequestId()
        );
    }

    /**
     * 按客户端严格序号应用 Outbox 增量变更。
     */
    @PostMapping("/sync/changes")
    public ApiEnvelope<SyncChangesVO> changes(
            @Valid @RequestBody SyncChangesDTO request,
            Authentication auth
    ) {
        return ApiEnvelope.success(
                incrementalSyncService.applyChanges(
                        request,
                        principalId(auth),
                        principalType(auth)
                ),
                RequestContext.getRequestId()
        );
    }

    private long principalId(Authentication auth) {
        return Long.parseLong(auth.getName());
    }

    private String principalType(Authentication auth) {
        return (String) auth.getDetails();
    }
}
