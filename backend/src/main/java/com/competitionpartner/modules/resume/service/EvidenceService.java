package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.EvidenceDtos.*;
import com.competitionpartner.modules.resume.mapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;

@Service
public class EvidenceService {
    private final ExperienceService experiences;private final ExperienceMapper versions;private final ExperienceAwardMapper awards;private final EvidenceMapper files;private final UserBlockMapper users;private final AccountService accounts;private final PrivateEvidenceStore store;private final Clock clock;
    public EvidenceService(ExperienceService experiences,ExperienceMapper versions,ExperienceAwardMapper awards,EvidenceMapper files,UserBlockMapper users,AccountService accounts,PrivateEvidenceStore store,Clock clock){this.experiences=experiences;this.versions=versions;this.awards=awards;this.files=files;this.users=users;this.accounts=accounts;this.store=store;this.clock=clock;}
    private void authorize(long actor,String id,long version){
        experiences.read(actor,id);if(version<1||version>9007199254740991L)throw EvidenceContent.invalid();
        if(versions.readVersion(actor,id,version)==null)throw missing();
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View list(long actor,String id,long version){authorize(actor,id,version);return new View(id,version,files.list(id,version).stream().map(Stored::item).toList());}
    @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
    public Item upload(long actor,String id,long version,String key,Upload input,MultipartFile file)throws IOException{
        authorize(actor,id,version);store.requireEnabled();
        if(key==null||!key.matches("[A-Za-z0-9_-]{16,100}")||input==null||file==null||file.getSize()>EvidenceContent.MAX_BYTES)throw EvidenceContent.invalid();
        if(input.awardId()!=null)ExperienceAwardService.validateAwardId(input.awardId());
        byte[] bytes;try(var in=file.getInputStream()){bytes=in.readNBytes(EvidenceContent.MAX_BYTES+1);}
        String media=EvidenceContent.validate(bytes,file.getContentType()),digest=PrivateEvidenceStore.digest(bytes);
        String requestHash=PrivateEvidenceStore.digest((version+":"+input.awardId()+":"+media+":"+digest).getBytes(StandardCharsets.UTF_8));
        var user=users.lockUser(actor);accounts.me(actor);if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        authorize(actor,id,version);
        var previous=files.receipt(id,key);
        if(previous!=null){if(!requestHash.equals(previous.requestHash()))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同材料请求");return previous.item();}
        if(input.awardId()!=null&&awards.read(id,version).stream().noneMatch(a->a.awardId().equals(input.awardId())))throw missing();
        if(files.list(id,version).size()>=5)throw new ApiException(HttpStatus.CONFLICT,"EVIDENCE_LIMIT","该经历版本已关联5份材料");
        String fileId=UUID.randomUUID().toString();
        // A DB rollback removes only this new object. Crash orphans are never publicly addressable.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCompletion(int status){if(status!=STATUS_COMMITTED)try{store.rollback(fileId);}catch(IOException e){org.slf4j.LoggerFactory.getLogger(EvidenceService.class).error("Evidence rollback cleanup failed");}}
        });
        store.write(fileId,bytes);
        var stored=new Stored(fileId,id,version,input.awardId(),media,bytes.length,clock.instant().truncatedTo(ChronoUnit.MICROS),digest,requestHash);
        files.insert(actor,key,stored);return stored.item();
    }
    public record Download(Item item,byte[] bytes) {}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Download download(long actor,String id,long version,String file)throws IOException{
        authorize(actor,id,version);ExperienceAwardService.validateAwardId(file);var found=files.find(id,version,file);if(found==null)throw missing();
        return new Download(found.item(),store.read(file,found.byteSize(),found.sha256()));
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"EVIDENCE_NOT_FOUND","未找到可访问的材料或版本");}
}
