package com.itxia.mcp;

import com.itxia.common.AuthUser;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import java.util.Map;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
class McpServerConfig {
    @Bean
    WebMvcStreamableServerTransportProvider webMvcStreamableServerTransportProvider(
            @Qualifier("mcpServerJsonMapper") JsonMapper mapper, McpServerStreamableHttpProperties properties) {
        return WebMvcStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(mapper))
                .mcpEndpoint(properties.getMcpEndpoint())
                .disallowDelete(properties.isDisallowDelete())
                .keepAliveInterval(properties.getKeepAliveInterval())
                .contextExtractor(request -> {
                    Object value = request.servletRequest().getAttribute(McpTokenFilter.USER_ATTRIBUTE);
                    return value instanceof AuthUser user
                            ? McpTransportContext.create(Map.of(McpTools.USER_CONTEXT_KEY, user))
                            : McpTransportContext.EMPTY;
                })
                .build();
    }
}
