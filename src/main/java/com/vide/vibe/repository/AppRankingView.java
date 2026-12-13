package com.vide.vibe.repository;

import java.time.Instant;
import java.util.UUID;

public interface AppRankingView {
    UUID getId();
    String getDescription();
    String getIconUrl();
    String getGithubUrl();
    Instant getClaimedAt();
    Double getVerifiedScore();
    Double getUserRatingAvg();
    Integer getUserRatingCount();
    long getVideoCount();
    long getImageCount();
    long getWorkflowCount();
    long getTagCount();
}
