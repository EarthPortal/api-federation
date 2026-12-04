package org.semantics.apigateway.artefacts.annotator;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * JSON body of POST /annotator. Same fields and defaults as the GET query parameters
 * Missing booleans are false, missing ontologies means all ontologies of the source
 */
public record AnnotatorRequest(
        @Schema(description = "The text to annotate.", example = "soil temperature and water quality", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "text is required")
        String text,

        @Schema(description = "Which source(s) to query, comma-separated.", example = "earthportal", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "database is required")
        String database,

        @Schema(description = "Restrict to these ontology acronyms (comma-separated). Empty = all ontologies of the source.", example = "")
        String ontologies,

        @JsonProperty("expand_mappings")
        @Schema(description = "Expand the mappings of the annotated classes.", defaultValue = "false")
        boolean expandMappings,

        @JsonProperty("exclude_numbers")
        @Schema(description = "Exclude numbers from the annotations.", defaultValue = "false")
        boolean excludeNumbers,

        @JsonProperty("exclude_synonyms")
        @Schema(description = "Exclude synonyms from the annotations.", defaultValue = "false")
        boolean excludeSynonyms,

        @JsonProperty("whole_word_only")
        @Schema(description = "Match whole words only.", defaultValue = "false")
        boolean wholeWordOnly,

        @JsonProperty("longest_only")
        @Schema(description = "Keep only the longest match when annotations overlap.", defaultValue = "false")
        boolean longestOnly,

        @JsonProperty("class_hierarchy_max_level")
        @Schema(description = "Include ancestors up to this level.", defaultValue = "None",
                allowableValues = {"None", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "All"})
        @Pattern(regexp = "None|All|[1-9]|10", flags = Pattern.Flag.CASE_INSENSITIVE,
                message = "class_hierarchy_max_level must be None, All or a number between 1 and 10")
        String classHierarchyMaxLevel
) {
}
