package com.xilitai.annotation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

/** 保存操作替换整份集合。三个集合及提交动作共用草稿版本。 */
public final class AnnotationRequests {
    private AnnotationRequests() {}

    public enum Round { PROPOSITION, RELATION }
    public enum Kind { PROPOSITION, RELATION }
    public enum RelationType { S, A, J, M, I }

    private static final String STABLE_ID = "[A-Za-z0-9_-]{1,64}";

    public record Segment(@NotNull @Pattern(regexp = STABLE_ID) String id,
                          @NotNull @PositiveOrZero Integer charStart,
                          @NotNull @Positive Integer charEnd) {}

    public record Proposition(@NotNull @Pattern(regexp = STABLE_ID) String id,
                              @NotBlank @Size(max = 32) String code,
                              @NotNull @Pattern(regexp = STABLE_ID) String segmentId,
                              @NotNull String text,
                              @Size(max = 32) String labelCode,
                              @Size(max = 32) String subLabelCode) {}

    public record Ref(@NotNull Kind kind, @NotNull @Pattern(regexp = STABLE_ID) String id) {}

    public record Relation(@NotNull @Pattern(regexp = STABLE_ID) String id,
                           @NotBlank @Size(max = 32) String code, @NotNull RelationType type,
                           @Valid Ref fromRef, @Valid Ref toRef,
                           List<@NotNull @Valid Ref> memberRefs) {}

    public record SaveSegments(@NotNull @PositiveOrZero Integer expectedVersion,
                               @NotNull List<@NotNull @Valid Segment> segments) {}

    public record SavePropositions(@NotNull @PositiveOrZero Integer expectedVersion,
                                   @NotNull List<@NotNull @Valid Proposition> propositions) {}

    public record SaveRelations(@NotNull @PositiveOrZero Integer expectedVersion,
                               @NotNull List<@NotNull @Valid Relation> relations) {}

    public record Submit(@NotNull @PositiveOrZero Integer expectedVersion, @NotNull Round round) {}

    public record Withdraw(@NotNull @PositiveOrZero Integer expectedVersion,
                           @NotNull @Positive Long submissionId) {}
}
