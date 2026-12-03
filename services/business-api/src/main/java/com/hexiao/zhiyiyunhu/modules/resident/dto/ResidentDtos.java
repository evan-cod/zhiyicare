package com.hexiao.zhiyiyunhu.modules.resident.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public final class ResidentDtos {

    private ResidentDtos() {
    }

    public record CreateResidentRequest(
            @NotBlank(message = "姓名必填") @Size(max = 64) String name,
            @NotBlank(message = "性别必填") @Pattern(regexp = "MALE|FEMALE|OTHER", message = "性别取值不合法") String gender,
            LocalDate birthDate,
            @Size(max = 64) String idCard,
            @Size(max = 32) String phone,
            @Size(max = 64) String contactName,
            @Size(max = 32) String contactPhone,
            @Size(max = 32) String contactRelation,
            @Size(max = 16) String careLevel,
            @Size(max = 1000) String healthNotes,
            @Size(max = 500) String allergyNotes) {
    }

    public record UpdateResidentRequest(
            @Size(max = 64) String name,
            @Pattern(regexp = "MALE|FEMALE|OTHER", message = "性别取值不合法") String gender,
            LocalDate birthDate,
            @Size(max = 64) String idCard,
            @Size(max = 32) String phone,
            @Size(max = 64) String contactName,
            @Size(max = 32) String contactPhone,
            @Size(max = 32) String contactRelation,
            @Size(max = 16) String careLevel,
            @Size(max = 1000) String healthNotes,
            @Size(max = 500) String allergyNotes,
            Integer version) {
    }

    /** 身份证仅返回脱敏结果，不返回密文。 */
    public record ResidentResponse(
            Long id, String residentNo, String name, String gender, LocalDate birthDate,
            String idCardMasked, String phone, String contactName, String contactPhone,
            String contactRelation, String careLevel, String healthNotes, String allergyNotes,
            String status, Integer version, String createdAt, String bedLabel,
            List<AssignmentView> caregivers) {
    }

    public record AssignmentView(Long caregiverId, String caregiverName, LocalDate startDate) {
    }

    public record AssignRequest(Long caregiverId, LocalDate startDate) {
    }
}
