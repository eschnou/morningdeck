package be.transcode.morningdeck.server.core.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PublicConfigDTO {
    private boolean emailVerificationEnabled;
    private boolean selfHostedMode;
    private boolean mcpEnabled;
}
