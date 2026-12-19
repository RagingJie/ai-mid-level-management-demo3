package com.example.aimiddle.student;

import com.example.aimiddle.common.ApiException;
import com.example.aimiddle.common.ErrorCode;
import com.example.aimiddle.common.TraceContext;
import com.example.aimiddle.log.CallLogCommand;
import com.example.aimiddle.log.CallLogService;
import com.example.aimiddle.security.DataMasker;
import com.example.aimiddle.security.OutputSanitizer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class StudentProfileService {

    private static final Logger log = LoggerFactory.getLogger(StudentProfileService.class);
    private static final String SCENE = "STUDENT_PROFILE";
    private static final String METHOD = "GET";
    private static final String PATH = "/api/v1/students/{studentId}/profile";

    private final StudentMockData studentMockData;
    private final DataMasker dataMasker;
    private final OutputSanitizer outputSanitizer;
    private final CallLogService callLogService;
    private final ObjectMapper objectMapper;

    public StudentProfileService(StudentMockData studentMockData, DataMasker dataMasker,
                                 OutputSanitizer outputSanitizer, CallLogService callLogService,
                                 ObjectMapper objectMapper) {
        this.studentMockData = studentMockData;
        this.dataMasker = dataMasker;
        this.outputSanitizer = outputSanitizer;
        this.callLogService = callLogService;
        this.objectMapper = objectMapper;
    }

    public StudentProfileView getProfile(String studentId) {
        long started = System.nanoTime();
        TraceContext.getOrCreate();
        if (studentId == null || studentId.isBlank() || studentId.length() > 64) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "学生 ID 不合法");
        }

        Optional<Student> found = studentMockData.findById(studentId);
        if (found.isEmpty()) {
            String maskedInputId = dataMasker.maskStudentId(studentId);
            callLogService.record(CallLogCommand.failed(SCENE, METHOD, PATH, null, null,
                    elapsedMs(started), ErrorCode.STUDENT_NOT_FOUND.getHttpStatus().value(),
                    ErrorCode.STUDENT_NOT_FOUND.getCode(), toJson(Map.of("studentId", maskedInputId)),
                    "未找到对应学生"));
            log.warn("[STUDENT_PROFILE] 学生不存在 traceId={} studentId={}",
                    TraceContext.getOrCreate(), maskedInputId);
            throw new ApiException(ErrorCode.STUDENT_NOT_FOUND);
        }

        Student student = found.get();
        List<String> safeTags = student.tags().stream().map(outputSanitizer::sanitize).toList();
        StudentProfileView profile = new StudentProfileView(
                dataMasker.maskStudentId(student.studentId()),
                dataMasker.maskName(student.name()),
                student.grade(),
                student.className(),
                safeTags);

        callLogService.record(CallLogCommand.success(SCENE, METHOD, PATH, null, null,
                elapsedMs(started), null, toJson(Map.of("studentId", profile.studentId())), toJson(profile)));
        log.info("[STUDENT_PROFILE] 查询成功 traceId={} studentId={} name={} grade={} className={} tags={}",
                TraceContext.getOrCreate(), profile.studentId(), profile.name(),
                profile.grade(), profile.className(), profile.tags());
        return profile;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return String.valueOf(value);
        }
    }

    private long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
