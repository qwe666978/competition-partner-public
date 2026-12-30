package com.competitionpartner.modules.user.dto;

import java.util.List;

public record MeResponse(String id, String email, String nickname, String school, String major,
                         String cityCode, String bio, String background, String visibility,
                         boolean discoverable, long version, boolean emailVerified, List<String> roles) {}
