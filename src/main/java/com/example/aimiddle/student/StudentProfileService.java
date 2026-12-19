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

/**
 * 学生画像查询服务。
 *
 * <p>数据来自 {@link StudentMockData} 中的 5 条虚构内存记录，不访问数据库或外部服务，也不调用 AI 底座。
 * 处理流程：校验学号 → 查找原始学生 → 生成脱敏视图（学号、姓名脱敏，标签经 OutputSanitizer 净化）
 * → 写入 {@code STUDENT_PROFILE} 调用日志并返回。
 *
 * <p>日志约定：成功日志的 provider、model、usage 均为 null；学生不存在时写一条 {@code FAILED} 日志
 * （errorCode 为 40401），其中请求摘要使用脱敏后的输入学号，再抛出 STUDENT_NOT_FOUND 异常；
 * 原始学号与原始姓名只存在于服务端内部，不会出现在响应或日志中。
 */
@Service
public class StudentProfileService {

    /** 本类日志记录器：仅输出脱敏后的学号、姓名、年级、班级、标签等业务摘要或告警。 */
    private static final Logger log = LoggerFactory.getLogger(StudentProfileService.class);
    /** 调用日志中的场景标识：学生画像固定为 STUDENT_PROFILE（调用日志共有 CHAT、RAG_ASK、STUDENT_PROFILE 三种场景）。 */
    private static final String SCENE = "STUDENT_PROFILE";
    /** 调用日志中记录的 HTTP 方法：画像查询固定为 GET。 */
    private static final String METHOD = "GET";
    /** 调用日志中记录的入口路径模板（固定字符串，不含真实学号，避免原始学号落日志）。 */
    private static final String PATH = "/api/v1/students/{studentId}/profile";

    /** 内存 Mock 学生数据源：按原始学号查找未脱敏的学生记录。 */
    private final StudentMockData studentMockData;
    /** 字段级脱敏器：学号保留首尾若干位、姓名保留首字符其余替换为 *，专门用于画像身份字段。 */
    private final DataMasker dataMasker;
    /** 统一出口净化器：先脱敏 PII 再替换敏感词，用于净化每个学生标签。 */
    private final OutputSanitizer outputSanitizer;
    /** 调用日志服务：负责写入画像查询的成功/失败日志，写入前统一脱敏并截断摘要；写日志失败不影响主业务。 */
    private final CallLogService callLogService;
    /** Jackson JSON 序列化器：把写日志用的 Map 或画像对象转成 JSON 摘要字符串。 */
    private final ObjectMapper objectMapper;

    /**
     * 构造器：由 Spring 注入学生数据源、脱敏净化组件、日志服务与 JSON 序列化器。
     *
     * @param studentMockData  内存 Mock 学生数据源
     * @param dataMasker       字段级脱敏器（学号、姓名）
     * @param outputSanitizer  统一出口净化器（标签净化）
     * @param callLogService   调用日志服务
     * @param objectMapper     Jackson JSON 序列化器
     */
    public StudentProfileService(StudentMockData studentMockData, DataMasker dataMasker,
                                 OutputSanitizer outputSanitizer, CallLogService callLogService,
                                 ObjectMapper objectMapper) {
        this.studentMockData = studentMockData;
        this.dataMasker = dataMasker;
        this.outputSanitizer = outputSanitizer;
        this.callLogService = callLogService;
        this.objectMapper = objectMapper;
    }

    /**
     * 按原始学号查询学生画像，返回脱敏后的视图并记录调用日志。
     *
     * @param studentId 查询入参：原始学号（如 S2025001），不能为空白且长度不能超过 64
     * @return 脱敏后的画像：学号保留首尾若干位、姓名保留首字符其余为 *，标签已做 PII 脱敏和敏感词替换
     * @throws ApiException 学号为 null、空白或超过 64 个字符时抛出 VALIDATION_ERROR（400）；
     *                      学生不存在时抛出 STUDENT_NOT_FOUND（404 / 40401），并先写入一条 FAILED 调用日志
     */
    public StudentProfileView getProfile(String studentId) {
        // 方法开始时记录纳秒时间戳，用于计算本次查询在调用日志中的整体耗时（毫秒）
        long started = System.nanoTime();
        // 确保当前线程已有链路追踪 ID（没有则新建），使响应与调用日志使用同一个 traceId
        TraceContext.getOrCreate();
        // 学号格式校验：为空或过长直接拒绝，此时尚未写调用日志
        if (studentId == null || studentId.isBlank() || studentId.length() > 64) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "学生 ID 不合法");
        }

        // 在内存 Mock 数据中按原始学号查找；Optional 为空表示学生不存在
        Optional<Student> found = studentMockData.findById(studentId);
        if (found.isEmpty()) {
            // 对学生不存在的场景，先把查询入参学号脱敏，再用于日志摘要与告警，避免原始学号泄露
            String maskedInputId = dataMasker.maskStudentId(studentId);
            // 记录 FAILED 日志：未调用底座，provider/model/usage/responseSummary 均为 null，请求摘要是脱敏学号的 JSON
            callLogService.record(CallLogCommand.failed(SCENE, METHOD, PATH, null, null,
                    elapsedMs(started), ErrorCode.STUDENT_NOT_FOUND.getHttpStatus().value(),
                    ErrorCode.STUDENT_NOT_FOUND.getCode(), toJson(Map.of("studentId", maskedInputId)),
                    "未找到对应学生"));
            // 告警日志同样只打印脱敏后的学号
            log.warn("[STUDENT_PROFILE] 学生不存在 traceId={} studentId={}",
                    TraceContext.getOrCreate(), maskedInputId);
            throw new ApiException(ErrorCode.STUDENT_NOT_FOUND);
        }

        // 从 Optional 中取出原始学生记录（含未脱敏字段，仅在本方法内部使用）
        Student student = found.get();
        // 对每个标签应用统一出口净化（PII 脱敏 + 敏感词替换），得到可安全返回的标签列表
        List<String> safeTags = student.tags().stream().map(outputSanitizer::sanitize).toList();
        // 组装对外画像：学号和姓名脱敏，年级、班级保持原值，标签使用净化后的 safeTags
        StudentProfileView profile = new StudentProfileView(
                dataMasker.maskStudentId(student.studentId()),
                dataMasker.maskName(student.name()),
                student.grade(),
                student.className(),
                safeTags);

        // 记录 SUCCESS 日志：请求摘要是脱敏学号 JSON，响应摘要是脱敏后的画像 JSON；未调用底座，provider/model/usage 为 null
        callLogService.record(CallLogCommand.success(SCENE, METHOD, PATH, null, null,
                elapsedMs(started), null, toJson(Map.of("studentId", profile.studentId())), toJson(profile)));
        // 业务摘要日志只打印脱敏后的画像字段，不打印原始学号与姓名
        log.info("[STUDENT_PROFILE] 查询成功 traceId={} studentId={} name={} grade={} className={} tags={}",
                TraceContext.getOrCreate(), profile.studentId(), profile.name(),
                profile.grade(), profile.className(), profile.tags());
        return profile;
    }

    /**
     * 把对象序列化为 JSON 字符串，用作调用日志的请求/响应摘要。
     * 序列化失败时回退为 {@code String.valueOf(value)}，保证写日志不会因序列化异常而中断业务。
     *
     * @param value 待序列化的对象（如 {@code Map.of("studentId", ...)} 或 StudentProfileView）
     * @return JSON 字符串；序列化失败时为对象的字符串表示
     */
    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            // 序列化异常被吞掉并降级为普通字符串，不影响画像查询结果
            return String.valueOf(value);
        }
    }

    /**
     * 计算从起始时间到当前的毫秒耗时。
     *
     * @param startedNanos 起始时刻的 System.nanoTime() 值（纳秒）
     * @return 经过的毫秒数（纳秒差除以 1_000_000，向下取整）
     */
    private long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
