package org.semantics.apigateway.artefacts.recommender;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * JSON body of POST /recommender. Same fields, defaults and limits as the GET query parameters
 * Missing fields take the GET default values
 */
public record RecommenderRequest(
        @Schema(description = "The text or keywords to analyze.", example = "soil water temperature plant growth", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "input is required")
        String input,

        @Schema(description = "Which source(s) to query, comma-separated.", example = "earthportal", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "database is required")
        String database,

        @JsonProperty("input_type")
        @Schema(description = "Type of input: free text or list of keywords.", defaultValue = "text")
        InputType inputType,

        @JsonProperty("output_type")
        @Schema(description = "Type of output: ranked ontologies or ranked ontology sets.", defaultValue = "ontologies")
        OutputType outputType,

        @Schema(description = "Restrict to these ontology acronyms (comma-separated). Empty = all ontologies of the source.", example = "")
        String ontologies,

        @JsonProperty("max_elements_set")
        @Schema(description = "Maximum number of ontologies per set. Used only when output_type = sets.",
                type = "integer", allowableValues = {"2", "3", "4"}, defaultValue = "3")
        @Min(value = 2, message = "max_elements_set must be between 2 and 4")
        @Max(value = 4, message = "max_elements_set must be between 2 and 4")
        Integer maxElementsSet,

        @JsonProperty("coverage_weight")
        @Schema(description = "Weight for the coverage score, between 0 and 1.", defaultValue = "0.55")
        @DecimalMin(value = "0", message = "coverage_weight must be between 0 and 1")
        @DecimalMax(value = "1", message = "coverage_weight must be between 0 and 1")
        Double coverageWeight,

        @JsonProperty("acceptance_weight")
        @Schema(description = "Weight for the acceptance score, between 0 and 1.", defaultValue = "0.15")
        @DecimalMin(value = "0", message = "acceptance_weight must be between 0 and 1")
        @DecimalMax(value = "1", message = "acceptance_weight must be between 0 and 1")
        Double acceptanceWeight,

        @JsonProperty("detail_weight")
        @Schema(description = "Weight for the detail score, between 0 and 1.", defaultValue = "0.15")
        @DecimalMin(value = "0", message = "detail_weight must be between 0 and 1")
        @DecimalMax(value = "1", message = "detail_weight must be between 0 and 1")
        Double detailWeight,

        @JsonProperty("specialization_weight")
        @Schema(description = "Weight for the specialization score, between 0 and 1.", defaultValue = "0.15")
        @DecimalMin(value = "0", message = "specialization_weight must be between 0 and 1")
        @DecimalMax(value = "1", message = "specialization_weight must be between 0 and 1")
        Double specializationWeight
) {
    /** Fills the missing fields with the same defaults as GET /recommender */
    public RecommenderRequest {
        if (inputType == null) inputType = InputType.text;
        if (outputType == null) outputType = OutputType.ontologies;
        if (ontologies == null) ontologies = "";
        if (maxElementsSet == null) maxElementsSet = 3;
        if (coverageWeight == null) coverageWeight = 0.55;
        if (acceptanceWeight == null) acceptanceWeight = 0.15;
        if (detailWeight == null) detailWeight = 0.15;
        if (specializationWeight == null) specializationWeight = 0.15;
    }
}
