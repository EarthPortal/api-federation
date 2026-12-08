package org.semantics.apigateway.artefacts.annotator;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * JSON body of POST /annotator. Only the text is in the body, the other parameters are in the URL like GET
 */
public record AnnotatorRequest(
        @Schema(description = "The text to annotate.", example = "soil temperature and water quality", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "text is required")
        String text
) {
}
