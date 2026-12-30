package com.competitionpartner.modules.resume.service;

import com.competitionpartner.modules.resume.dto.ExperienceDtos.Item;
import com.competitionpartner.modules.resume.dto.PublicationSettingsDtos.*;
import com.competitionpartner.modules.resume.mapper.ExperienceAwardMapper;
import java.util.List;
import org.springframework.stereotype.Component;

/** Both previews and real publications use the same explicit, evidence-free projection. */
@Component
public class PublicationContentProjector {
    private final ExperienceAwardMapper awards;
    public PublicationContentProjector(ExperienceAwardMapper awards) { this.awards=awards; }
    private boolean selected(int mask, Field field) { return (mask & (1 << field.ordinal())) != 0; }

    public Content project(Item item, int mask) {
        var selectedAwards=selected(mask,Field.AWARDS)
            ? awards.read(item.id(),item.version()).stream()
                .map(a -> new Award(a.name(),a.levelText(),a.awardedOn(),"USER_CLAIM")).toList()
            : List.<Award>of();
        return new Content(item.title(),item.categoryCode(),"USER_CLAIM",
            selected(mask,Field.ROLE) ? item.roleText() : null,
            selected(mask,Field.RESULT) ? item.resultText() : null,
            selected(mask,Field.START_DATE) ? item.startDate() : null,
            selected(mask,Field.END_DATE) ? item.endDate() : null,selectedAwards);
    }
}
