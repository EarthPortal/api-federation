package org.semantics.apigateway.artefacts.annotator;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.semantics.apigateway.model.user.User;
import org.semantics.apigateway.service.auth.AuthService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/")
@CrossOrigin
@Tag(name = "Annotator")
public class AnnotatorController {
    private final AnnotatorService annotatorService;
    private final AuthService authService;

    public AnnotatorController(AnnotatorService annotatorService, AuthService authService) {
        this.annotatorService = annotatorService;
        this.authService = authService;
    }

    @Operation(summary = "Annotate a text with concepts from the catalogue.",
            description = "Only OntoPortal portals are used. Empty database = all OntoPortal portals. "
                    + "The text is sent in the URL, which is limited in size. For long texts (more than ~5000 characters), use POST /annotator.")
    @SecurityRequirement(name = "BearerAuth")
    @GetMapping(value = "/annotator")
    public Object annotate(
            @Parameter(description = "The text to annotate", example = "soil temperature and water quality")
            @RequestParam @NotBlank(message = "text is required") String text,
            @Parameter(description = "Which source to query (e.g. earthportal).", example = "earthportal")
            @RequestParam(required = false, defaultValue = "") String database,
            @Parameter(description = "Restrict to these ontology acronyms (comma-separated). Empty = all ontologies of the source.", example = "ENVTHES")
            @RequestParam(required = false, defaultValue = "") String ontologies,
            @Parameter(description = "Expand the mappings of the annotated classes.")
            @RequestParam(name = "expand_mappings", required = false, defaultValue = "false") boolean expandMappings,
            @Parameter(description = "Exclude numbers from the annotations.")
            @RequestParam(name = "exclude_numbers", required = false, defaultValue = "false") boolean excludeNumbers,
            @Parameter(description = "Exclude synonyms from the annotations.")
            @RequestParam(name = "exclude_synonyms", required = false, defaultValue = "false") boolean excludeSynonyms,
            @Parameter(description = "Match whole words only.")
            @RequestParam(name = "whole_word_only", required = false, defaultValue = "false") boolean wholeWordOnly,
            @Parameter(description = "Keep only the longest match when annotations overlap.")
            @RequestParam(name = "longest_only", required = false, defaultValue = "false") boolean longestOnly,
            @Parameter(description = "Include ancestors up to this level.",
                    schema = @Schema(allowableValues = {"None", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "All"}, defaultValue = "None"))
            @RequestParam(name = "class_hierarchy_max_level", required = false, defaultValue = "None")
            @Pattern(regexp = "None|All|[1-9]|10", flags = Pattern.Flag.CASE_INSENSITIVE,
                    message = "class_hierarchy_max_level must be None, All or a number between 1 and 10") String classHierarchyMaxLevel
    ) {
        User user = authService.tryGetCurrentUser();
        return annotatorService.performAnnotation(database, text, ontologies, expandMappings, excludeNumbers, excludeSynonyms, wholeWordOnly, longestOnly, classHierarchyMaxLevel, user);
    }

    @Operation(summary = "Annotate a long text with concepts from the catalogue.",
            description = "Only OntoPortal portals are used. Empty database = all OntoPortal portals. "
                    + "Same as GET /annotator, but the text is sent in the JSON body. The other parameters stay in the URL. Use it for long texts.")
    @SecurityRequirement(name = "BearerAuth")
    @PostMapping(value = "/annotator", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object annotatePost(
            @Valid @RequestBody AnnotatorRequest request,
            @Parameter(description = "Which source to query (e.g. earthportal).", example = "earthportal")
            @RequestParam(required = false, defaultValue = "") String database,
            @Parameter(description = "Restrict to these ontology acronyms (comma-separated). Empty = all ontologies of the source.", example = "ENVTHES")
            @RequestParam(required = false, defaultValue = "") String ontologies,
            @Parameter(description = "Expand the mappings of the annotated classes.")
            @RequestParam(name = "expand_mappings", required = false, defaultValue = "false") boolean expandMappings,
            @Parameter(description = "Exclude numbers from the annotations.")
            @RequestParam(name = "exclude_numbers", required = false, defaultValue = "false") boolean excludeNumbers,
            @Parameter(description = "Exclude synonyms from the annotations.")
            @RequestParam(name = "exclude_synonyms", required = false, defaultValue = "false") boolean excludeSynonyms,
            @Parameter(description = "Match whole words only.")
            @RequestParam(name = "whole_word_only", required = false, defaultValue = "false") boolean wholeWordOnly,
            @Parameter(description = "Keep only the longest match when annotations overlap.")
            @RequestParam(name = "longest_only", required = false, defaultValue = "false") boolean longestOnly,
            @Parameter(description = "Include ancestors up to this level.",
                    schema = @Schema(allowableValues = {"None", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "All"}, defaultValue = "None"))
            @RequestParam(name = "class_hierarchy_max_level", required = false, defaultValue = "None")
            @Pattern(regexp = "None|All|[1-9]|10", flags = Pattern.Flag.CASE_INSENSITIVE,
                    message = "class_hierarchy_max_level must be None, All or a number between 1 and 10") String classHierarchyMaxLevel
    ) {
        User user = authService.tryGetCurrentUser();
        return annotatorService.performAnnotation(database, request.text(), ontologies, expandMappings, excludeNumbers, excludeSynonyms, wholeWordOnly, longestOnly, classHierarchyMaxLevel, user);
    }
}
