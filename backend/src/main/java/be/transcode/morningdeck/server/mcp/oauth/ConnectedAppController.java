package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import be.transcode.morningdeck.server.mcp.McpProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Lets users see and disconnect the apps they connected through MCP. */
@RestController
@RequestMapping("/users/me/connected-apps")
@ConditionalOnMcpEnabled
@RequiredArgsConstructor
public class ConnectedAppController {

    private final ConnectedAppService connectedAppService;
    private final McpProperties properties;

    @GetMapping
    public ConnectedApps list(@AuthenticationPrincipal UserDetails user) {
        return new ConnectedApps(properties.resourceUrl(), connectedAppService.list(user.getUsername()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> disconnect(@AuthenticationPrincipal UserDetails user, @PathVariable String id) {
        connectedAppService.disconnect(user.getUsername(), id);
        return ResponseEntity.noContent().build();
    }

    /** @param mcpUrl the address to give to an agent */
    public record ConnectedApps(String mcpUrl, List<ConnectedAppService.ConnectedApp> apps) {
    }
}
