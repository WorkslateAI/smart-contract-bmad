package ai.generalcontracts.gateway.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Keeps the documented /swagger-ui.html entry URL working now that the
 * springdoc built-in UI page is disabled (springdoc.swagger-ui.enabled=false).
 * /swagger-ui/index.html is the committed static page
 * (static/swagger-ui/index.html) that fetches /v3/api-docs at runtime.
 * Only registered when springdoc's own welcome controller is off, so the two
 * never collide on the same mapping.
 */
@Controller
@ConditionalOnProperty(name = "springdoc.swagger-ui.enabled", havingValue = "false")
public class SwaggerUiRedirectController {

    @GetMapping("/swagger-ui.html")
    public String redirectToSwaggerUiIndex() {
        return "redirect:/swagger-ui/index.html";
    }
}
