package com.competitionpartner.modules.resume.dto;

import java.time.Instant;
import java.util.List;
public final class EvidenceDtos {
    private EvidenceDtos() {}
    public record Upload(String awardId) {}
    public record Item(String id,String experienceId,long version,String awardId,String mediaType,long byteSize,Instant createdAt) {}
    public record View(String experienceId,long version,List<Item> files) {}
    // Storage and receipt fields are never serialized to clients.
    public record Stored(String id,String experienceId,long version,String awardId,String mediaType,long byteSize,Instant createdAt,String sha256,String requestHash) {
        public Item item(){return new Item(id,experienceId,version,awardId,mediaType,byteSize,createdAt);}
    }
}
