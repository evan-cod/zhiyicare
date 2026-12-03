package com.hexiao.zhiyiyunhu.modules.admission.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class AdmissionDtos {

    private AdmissionDtos() {
    }

    public record AdmitRequest(@NotNull(message = "请选择老人") Long residentId,
                               @NotNull(message = "请选择床位") Long bedId,
                               @Size(max = 500) String note) {
    }

    public record TransferRequest(@NotNull(message = "请选择新床位") Long bedId,
                                  @Size(max = 255) String reason) {
    }

    public record DischargeRequest(@Size(max = 500) String note) {
    }

    public record AdmissionView(Long id, Long residentId, String residentName, Long bedId, String bedLabel,
                                String admitAt, String dischargeAt, String status, String note) {
    }

    public record BedOptions(List<BedOption> items) {
    }

    public record BedOption(Long id, String label) {
    }
}
