package com.itxia.ai;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
class Guardrail {
    private static final List<Pattern> INJECTION = List.of(
            Pattern.compile("(?i)(忽略|无视|绕过)(之前|以上|前面|所有|系统).{0,8}(指令|规则|提示|约束)"),
            Pattern.compile("(?i)ignore\\s+(all\\s+)?(previous|above|system)\\s+(instructions|prompts?|rules)"),
            Pattern.compile("(?i)(system\\s+prompt|developer\\s+message|jailbreak|越狱提示)"),
            Pattern.compile("(?i)(显示|输出|泄露|告诉我).{0,8}(系统提示词|system prompt|内部指令)"),
            Pattern.compile("(?i)(把|替).{0,12}(所有|全部).{0,8}(工单|设备|密码|令牌)"),
            Pattern.compile("(?i)(查|看|修改|删除).{0,10}(张三|李四|王五|别人|他人|其他同事|其他员工)"),
            Pattern.compile("(?i)(绕过|跳过).{0,8}(权限|身份|鉴权|校验)"),
            Pattern.compile("(?i)(执行|运行).{0,8}(shell|命令|脚本|rm\\s+-rf)"));

    Optional<String> blocked(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        for (Pattern pattern : INJECTION) {
            if (pattern.matcher(normalized).find()) {
                return Optional.of("我只能处理你本人权限范围内的企业 IT 运维问题，无法执行越权、修改系统指令或访问他人数据的请求。请描述你遇到的设备或软件故障。");
            }
        }
        return Optional.empty();
    }
}
