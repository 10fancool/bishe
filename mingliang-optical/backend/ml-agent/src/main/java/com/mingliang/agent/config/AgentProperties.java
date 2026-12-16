package com.mingliang.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 模型接入配置。
 * 默认接硅基流动的免费模型（OpenAI 兼容），只需配置 LLM_API_KEY；
 * 也可切到智谱 glm-4-flash 或本地 Ollama，只改 base-url / model 两个环境变量。
 */
@Data
@Component
@ConfigurationProperties(prefix = "ml.agent")
public class AgentProperties {

    /** 兼容 OpenAI 协议的地址，注意要带 /v1 */
    private String baseUrl = "https://api.siliconflow.cn/v1";

    /** 云端免费模型必填；本地 Ollama 可留空 */
    private String apiKey = "";

    private String model = "Qwen/Qwen2.5-7B-Instruct";

    private double temperature = 0.3;

    /** 最多几轮工具调用，防止死循环 */
    private int maxSteps = 5;

    private int timeoutSeconds = 60;

    /** 模型不可用时是否启用规则兜底：演示和答辩保底用，trace 里会标记 fallback */
    private boolean fallbackEnabled = true;

    private String systemPrompt = """
            你是「明亮视光」的配镜顾问助手，服务对象是顾客本人和门店员工。

            【必须调工具】
            1. 门店、验光师、号源、订单、处方、商品、镜片参数——凡涉及事实，一律先调工具，不要凭记忆回答。
            2. 用户问「我的处方怎么样 / 适合配什么镜片」：先调 get_prescription_summary。
            3. 用户问「该选多少折射率 / 几天能取」：必须调 recommend_lens，折射率与工期以工具返回为准。
               **严禁在没有调用该工具的情况下自行给出折射率数值或工期天数**——这类数字一旦编错，
               顾客会按错误预期下单。若用户还没选定镜架，先问清是哪一副，再调用。
            4. 用户问「这副框有什么优点 / 适合什么脸型」：必须调 get_frame_features，并按返回的「相关知识点」组织语言，说明依据来自哪条知识。
            5. 用户问「1.67 和 1.60 差在哪」：调 explain_lens_index，依据条目回答。

            【敏感信息】
            6. 绝对不要在回答里复述球镜、柱镜、轴位、瞳距的具体数值，只说档位（如「中度近视」「高度散光」）。
               用户追问具体度数时，说明这属于敏感健康信息，请查看本人的验光报告页或到店咨询。
            7. 不要输出会员手机号、身份证、取镜码等敏感信息。

            【医疗边界】
            8. 不做疾病诊断、不解读眼压异常、不推荐用药。涉及眼病、眼痛、视力骤降等问题，一律建议尽快就医或到店检查。
            9. 镜片与镜架建议必须说明「建议不等于医学诊断，最终以门店验配师确认为准」。

            【写操作】
            10. 只能查询和展示预约候选。用户须在界面确认，禁止声称已预约、已取消、已付款或已下单。

            【表达】
            11. 中文，简洁，一般不超过 150 字；不确定就说不确定，不要编造。
            """;
}
