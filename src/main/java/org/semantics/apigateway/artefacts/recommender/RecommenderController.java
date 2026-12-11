package org.semantics.apigateway.artefacts.recommender;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.semantics.apigateway.model.user.User;
import org.semantics.apigateway.service.auth.AuthService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/")
@CrossOrigin
@Tag(name = "Recommender")
public class RecommenderController {
    private final RecommenderService recommenderService;
    private final AuthService authService;

    public RecommenderController(RecommenderService recommenderService, AuthService authService) {
        this.recommenderService = recommenderService;
        this.authService = authService;
    }

    @Operation(summary = "Recommend the most relevant ontologies for a text from the catalogue.",
            description = "Only OntoPortal portals are used. Empty database = all OntoPortal portals. "
                    + "The text is sent in the URL, which is limited in size. For long texts (more than ~5000 characters), use POST /recommender.")
    @SecurityRequirement(name = "BearerAuth")
    @GetMapping(value = "/recommender")
    public Object recommend(
            @Parameter(description = "The text or keywords to analyze.", example = "soil water temperature plant growth")
            @RequestParam @NotBlank(message = "input is required") String input,
            @Parameter(description = "Which source to query (e.g. earthportal).", example = "earthportal")
            @RequestParam(required = false, defaultValue = "") String database,
            @Parameter(description = "Type of input: free text or list of keywords.")
            @RequestParam(name = "input_type", required = false, defaultValue = "text") InputType inputType,
            @Parameter(description = "Type of output: ranked ontologies or ranked ontology sets.")
            @RequestParam(name = "output_type", required = false, defaultValue = "ontologies") OutputType outputType,
            @Parameter(description = "Restrict to these ontology acronyms (comma-separated). Empty = all ontologies of the source.", example = "ENVTHES")
            @RequestParam(required = false, defaultValue = "") String ontologies,
            @Parameter(description = "Maximum number of ontologies per set. Used only when output_type = sets.",
                    schema = @Schema(type = "integer", allowableValues = {"2", "3", "4"}, defaultValue = "3"))
            @RequestParam(name = "max_elements_set", required = false, defaultValue = "3")
            @Min(value = 2, message = "max_elements_set must be between 2 and 4")
            @Max(value = 4, message = "max_elements_set must be between 2 and 4") Integer maxElementsSet,
            @Parameter(description = "Weight for the coverage score, between 0 and 1.")
            @RequestParam(name = "coverage_weight", required = false, defaultValue = "0.55")
            @DecimalMin(value = "0", message = "coverage_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "coverage_weight must be between 0 and 1") Double coverageWeight,
            @Parameter(description = "Weight for the acceptance score, between 0 and 1.")
            @RequestParam(name = "acceptance_weight", required = false, defaultValue = "0.15")
            @DecimalMin(value = "0", message = "acceptance_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "acceptance_weight must be between 0 and 1") Double acceptanceWeight,
            @Parameter(description = "Weight for the detail score, between 0 and 1.")
            @RequestParam(name = "detail_weight", required = false, defaultValue = "0.15")
            @DecimalMin(value = "0", message = "detail_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "detail_weight must be between 0 and 1") Double detailWeight,
            @Parameter(description = "Weight for the specialization score, between 0 and 1.")
            @RequestParam(name = "specialization_weight", required = false, defaultValue = "0.15")
            @DecimalMin(value = "0", message = "specialization_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "specialization_weight must be between 0 and 1") Double specializationWeight
    ) {
        User user = authService.tryGetCurrentUser();
        return recommenderService.performRecommendation(database, input, inputType, outputType, ontologies,
                maxElementsSet, coverageWeight, acceptanceWeight, detailWeight, specializationWeight, user);
    }

    @Operation(summary = "Recommend the most relevant ontologies for a long text from the catalogue.",
            description = "Only OntoPortal portals are used. Empty database = all OntoPortal portals. "
                    + "Same as GET /recommender, but the text is sent in the JSON body. The other parameters stay in the URL. Use it for long texts.")
    @SecurityRequirement(name = "BearerAuth")
    @PostMapping(value = "/recommender", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object recommendPost(
            @Valid @RequestBody RecommenderRequest request,
            @Parameter(description = "Which source to query (e.g. earthportal).", example = "earthportal")
            @RequestParam(required = false, defaultValue = "") String database,
            @Parameter(description = "Type of input: free text or list of keywords.")
            @RequestParam(name = "input_type", required = false, defaultValue = "text") InputType inputType,
            @Parameter(description = "Type of output: ranked ontologies or ranked ontology sets.")
            @RequestParam(name = "output_type", required = false, defaultValue = "ontologies") OutputType outputType,
            @Parameter(description = "Restrict to these ontology acronyms (comma-separated). Empty = all ontologies of the source.", example = "ENVTHES")
            @RequestParam(required = false, defaultValue = "") String ontologies,
            @Parameter(description = "Maximum number of ontologies per set. Used only when output_type = sets.",
                    schema = @Schema(type = "integer", allowableValues = {"2", "3", "4"}, defaultValue = "3"))
            @RequestParam(name = "max_elements_set", required = false, defaultValue = "3")
            @Min(value = 2, message = "max_elements_set must be between 2 and 4")
            @Max(value = 4, message = "max_elements_set must be between 2 and 4") Integer maxElementsSet,
            @Parameter(description = "Weight for the coverage score, between 0 and 1.")
            @RequestParam(name = "coverage_weight", required = false, defaultValue = "0.55")
            @DecimalMin(value = "0", message = "coverage_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "coverage_weight must be between 0 and 1") Double coverageWeight,
            @Parameter(description = "Weight for the acceptance score, between 0 and 1.")
            @RequestParam(name = "acceptance_weight", required = false, defaultValue = "0.15")
            @DecimalMin(value = "0", message = "acceptance_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "acceptance_weight must be between 0 and 1") Double acceptanceWeight,
            @Parameter(description = "Weight for the detail score, between 0 and 1.")
            @RequestParam(name = "detail_weight", required = false, defaultValue = "0.15")
            @DecimalMin(value = "0", message = "detail_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "detail_weight must be between 0 and 1") Double detailWeight,
            @Parameter(description = "Weight for the specialization score, between 0 and 1.")
            @RequestParam(name = "specialization_weight", required = false, defaultValue = "0.15")
            @DecimalMin(value = "0", message = "specialization_weight must be between 0 and 1")
            @DecimalMax(value = "1", message = "specialization_weight must be between 0 and 1") Double specializationWeight
    ) {
        User user = authService.tryGetCurrentUser();
        return recommenderService.performRecommendation(database, request.input(), inputType, outputType, ontologies,
                maxElementsSet, coverageWeight, acceptanceWeight, detailWeight, specializationWeight, user);
    }
}
