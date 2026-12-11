package org.semantics.apigateway.artefacts.recommender;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * JSON body of POST /recommender. Only the text is in the body, the other parameters are in the URL like GET
 */
public record RecommenderRequest(
        @Schema(description = "The text or keywords to analyze.", example = "soil water temperature plant growth", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "input is required")
        String input
) {
}
