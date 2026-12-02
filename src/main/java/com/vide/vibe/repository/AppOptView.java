package com.vide.vibe.repository;

import com.vide.vibe.model.App;

import java.util.UUID;

/** App summary for the "An app like…" dropdown. */
public interface AppOptView {
    UUID getId();
    String getName();
    String getSlug();
    String getIconUrl();
    App.Visibility getVisibility();
    String getDescription();
}
