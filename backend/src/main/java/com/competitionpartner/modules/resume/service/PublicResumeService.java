package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.PublicResumeDtos.*;
import com.competitionpartner.modules.resume.mapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class PublicResumeService {
    private static final long MAX=9007199254740991L;
    private final PublicResumeMapper publications;
    private final PublicationSettingsMapper settings;
    private final ExperienceService experiences;
    private final ExperienceMapper versions;
    private final UserBlockMapper users;
    private final PublicationContentProjector projector;
    private final ResumeSourceMapper sources;
    private final ResumeVerificationMapper verifications;
    private final AwardVerificationMapper awardVerifications;
    private final ExperienceAwardMapper awards;
    private final Clock clock;
    private final com.competitionpartner.modules.review.service.ReviewSummaryService summaries;

    public PublicResumeService(PublicResumeMapper publications,PublicationSettingsMapper settings,
            ExperienceService experiences,ExperienceMapper versions,UserBlockMapper users,
            PublicationContentProjector projector,Clock clock,ResumeSourceMapper sources,ResumeVerificationMapper verifications,AwardVerificationMapper awardVerifications,ExperienceAwardMapper awards,
            com.competitionpartner.modules.review.service.ReviewSummaryService summaries) {
        this.summaries=summaries;
        this.publications=publications;
        this.settings=settings;
        this.experiences=experiences;
        this.versions=versions;
        this.users=users;
        this.projector=projector;
        this.clock=clock;
        this.sources=sources;this.verifications=verifications;this.awardVerifications=awardVerifications;this.awards=awards;
    }

    private UserBlockMapper.LockedUser active(long actor) {
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        return user;
    }
    private boolean available(PublicResumeMapper.Profile p,UserBlockMapper.LockedUser u,long eligibility) {
        return p!=null && p.enabled() && "ACTIVE".equals(u.status()) && "ADULT".equals(u.ageBand())
            && p.eligibilityVersion()==eligibility;
    }
    public Profile profile(long actor) {
        var user=active(actor);
        var p=publications.profile(actor);
        if(p==null) return new Profile(null,"",0,0,false,"DISABLED",false);
        boolean visible=available(p,user,publications.user(actor).eligibilityVersion());
        return new Profile(p.publicId(),p.publicName(),p.version(),p.generation(),p.enabled(),
            !p.enabled()?"DISABLED":visible?"ENABLED":"RECONFIRM_REQUIRED",visible);
    }
    public static String validate(SaveProfile input,String key) {
        if(input==null || !version(input.expectedVersion(),0) || input.enabled()==null
            || input.consentAccepted()==null || !"PUBLIC_RESUME_V1".equals(input.policyVersion())
            || input.publicName()==null) throw invalid();
        key(key);
        String name=input.publicName().strip();
        if(name.codePointCount(0,name.length())>40 || name.codePoints().anyMatch(Character::isISOControl)
            || (input.enabled() && (name.isBlank() || !input.consentAccepted()))) throw invalid();
        return name;
    }
    public static void validate(Publish input,String key) {
        if(input!=null && input.expectedAwardVerificationSettingsVersion()!=null && (input.expectedAwardVerificationSettingsVersion()<0 || input.expectedAwardVerificationSettingsVersion()>MAX)) throw invalid();
        if(input!=null && input.expectedVerificationSettingsVersion()!=null && (input.expectedVerificationSettingsVersion()<0 || input.expectedVerificationSettingsVersion()>MAX)) throw invalid();
        if(input==null || !version(input.expectedVersion(),0) || !reference(input.expectedProfileVersion())
            || !reference(input.expectedContentVersion()) || !reference(input.expectedSettingsVersion())
            || !"PUBLIC_RESUME_V1".equals(input.policyVersion()) || !Boolean.TRUE.equals(input.consentAccepted())
            || (input.expectedSourceSettingsVersion()!=null && (input.expectedSourceSettingsVersion()<0 || input.expectedSourceSettingsVersion()>MAX))) throw invalid();
        key(key);
    }
    public ProfileReceipt saveProfile(long actor,String key,SaveProfile input) {
        String name=validate(input,key);
        var user=active(actor);
        String hash=hash("PROFILE:"+input.expectedVersion()+":"+input.enabled()+":"+input.consentAccepted()+":"+input.policyVersion()+":"+name);
        var command=publications.profileCommand(actor,key);
        if(command!=null) {
            same(hash,command.requestHash());
            return new ProfileReceipt(command.publicId(),command.version(),command.generation(),command.enabled(),command.recordedAt());
        }
        if(input.enabled() && !"ADULT".equals(user.ageBand())) throw age();
        var before=publications.profile(actor);
        if((before==null?0:before.version())!=input.expectedVersion()) throw changed();
        long eligibility=publications.user(actor).eligibilityVersion();
        long generation=before==null?1:before.generation();
        // Closing, reopening and lost eligibility start a new consent lifetime.
        // An explicitly confirmed public-name edit does not republish or reorder entries.
        if(before!=null && (!input.enabled() || !before.enabled() || before.eligibilityVersion()!=eligibility)) generation=next(generation);
        var after=new PublicResumeMapper.Profile(before==null?UUID.randomUUID().toString():before.publicId(),name,
            next(input.expectedVersion()),generation,eligibility,input.enabled(),now());
        publications.saveProfile(actor,after);
        publications.rememberProfile(actor,key,hash,after,input.consentAccepted());
        return new ProfileReceipt(after.publicId(),after.version(),after.generation(),after.enabled(),after.recordedAt());
    }
    public Entry entry(long actor,String id) {
        var user=active(actor);
        var current=experiences.read(actor,id);
        var e=publications.entry(id);
        if(e==null) return new Entry(0,null,null,false,"NOT_PUBLISHED",false,0,0,0);
        var p=publications.profile(actor);
        long eligibility=publications.user(actor).eligibilityVersion();
        var s=settings.read(id);
        var source=sources.read(id);
        var verification=verifications.read(id);
        var awardVerification=awardVerifications.read(id);
        String state;
        if(!e.enabled()) state="WITHDRAWN";
        else if(!available(p,user,eligibility)) state="PAGE_DISABLED";
        else if(e.profileGeneration()!=p.generation() || e.eligibilityVersion()!=eligibility) state="RECONFIRM_REQUIRED";
        else if(e.contentVersion()!=current.version()) state="CONTENT_CHANGED";
        else if(e.awardVerificationSettingsVersion()!=(awardVerification==null?0:awardVerification.version()) || (awardVerification!=null && awardVerification.selectedCount()>0 && awardVerification.contentVersion()!=current.version())) state="SETTINGS_CHANGED";
        else if(e.verificationSettingsVersion()!=(verification==null?0:verification.version()) || (verification!=null && verification.enabled() && verification.contentVersion()!=current.version())) state="SETTINGS_CHANGED";
        else if(e.sourceSettingsVersion()!=(source==null?0:source.version()) || (source!=null && source.enabled() && source.contentVersion()!=current.version())) state="SETTINGS_CHANGED";
        else if(s==null || !s.enabled() || s.version()!=e.settingsVersion() || s.fieldMask()!=e.fieldMask()) state="SETTINGS_CHANGED";
        else state="PUBLISHED";
        return new Entry(e.version(),e.contentVersion(),e.settingsVersion(),e.enabled(),state,"PUBLISHED".equals(state),e.sourceSettingsVersion(),e.verificationSettingsVersion(),e.awardVerificationSettingsVersion());
    }
    public EntryReceipt publish(long actor,String id,String key,Publish input) {
        experiences.read(actor,id);
        validate(input,key);
        var user=active(actor);
        long requestedSource=input.expectedSourceSettingsVersion()==null?0:input.expectedSourceSettingsVersion();
        long requestedVerification=input.expectedVerificationSettingsVersion()==null?0:input.expectedVerificationSettingsVersion();
        long requestedAwards=input.expectedAwardVerificationSettingsVersion()==null?0:input.expectedAwardVerificationSettingsVersion();
        // Preserve hashes of legacy requests/receipts when source version is zero.
        String hash=hash("PUBLISH:"+input.expectedVersion()+":"+input.expectedProfileVersion()+":"
            +input.expectedContentVersion()+":"+input.expectedSettingsVersion()+":"+input.policyVersion()+":"+input.consentAccepted()
            +(requestedSource==0?"":":SOURCE:"+requestedSource)+(requestedVerification==0?"":":VERIFICATION:"+requestedVerification)+(requestedAwards==0?"":":AWARD_VERIFICATION:"+requestedAwards));
        var oldCommand=publications.entryCommand(id,key);
        if(oldCommand!=null) return replay(oldCommand,hash);
        var current=experiences.read(actor,id);
        var p=publications.profile(actor);
        long eligibility=publications.user(actor).eligibilityVersion();
        if(!"ADULT".equals(user.ageBand())) throw age();
        if(!available(p,user,eligibility) || p.version()!=input.expectedProfileVersion()) throw changed();
        var before=publications.entry(id);
        var s=settings.read(id);
        var source=sources.read(id);
        var verification=verifications.read(id);
        var awardVerification=awardVerifications.read(id);
        if((before==null?0:before.version())!=input.expectedVersion() || current.version()!=input.expectedContentVersion()
            || s==null || !s.enabled() || s.contentVersion()!=current.version() || s.version()!=input.expectedSettingsVersion()) throw changed();
        if(requestedSource!=(source==null?0:source.version()) || (source!=null && source.enabled() && source.contentVersion()!=current.version())) throw changed();
        if(source!=null && source.enabled() && sources.eligible(actor,id,current.version())==null) throw changed();
        if(requestedVerification!=(verification==null?0:verification.version()) || (verification!=null && verification.enabled() && (verification.contentVersion()!=current.version() || verifications.eligible(actor,id,current.version(),verification.requestId())==null))) throw changed();
        if(requestedAwards!=(awardVerification==null?0:awardVerification.version()) || (awardVerification!=null && awardVerification.selectedCount()>0 && (awardVerification.contentVersion()!=current.version() || ((s.fieldMask() & 16)!=0 && !validAwardSelection(actor,id,current.version(),awardVerification.selectedCount()))))) throw changed();
        var after=new PublicResumeMapper.Entry(next(input.expectedVersion()),p.generation(),eligibility,
            current.version(),s.version(),s.fieldMask(),true,now(),requestedSource,requestedVerification,requestedAwards);
        publications.saveEntry(actor,id,after);
        publications.rememberEntry(id,key,hash,after,true);
        return receipt(after);
    }
    public EntryReceipt withdraw(long actor,String id,String key,Withdraw input) {
        experiences.read(actor,id);
        if(input==null || !version(input.expectedVersion(),1)) throw invalid();
        key(key);
        active(actor);
        String hash=hash("WITHDRAW:"+input.expectedVersion());
        var oldCommand=publications.entryCommand(id,key);
        if(oldCommand!=null) return replay(oldCommand,hash);
        var before=publications.entry(id);
        if(before==null || before.version()!=input.expectedVersion()) throw changed();
        var after=new PublicResumeMapper.Entry(next(before.version()),before.profileGeneration(),before.eligibilityVersion(),
            before.contentVersion(),before.settingsVersion(),before.fieldMask(),false,now(),before.sourceSettingsVersion(),before.verificationSettingsVersion(),before.awardVerificationSettingsVersion());
        publications.saveEntry(actor,id,after);
        publications.rememberEntry(id,key,hash,after,false);
        return receipt(after);
    }
    public Page publicPage(String publicId,int page,int size) {
        if(page<1 || page>1000000 || size<1 || size>50) throw invalid();
        if(publicId==null || !publicId.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw missing();
        Long owner=publications.owner(publicId);
        if(owner==null) throw missing();
        // This short owner lock serializes reads with withdrawal, revisions and eligibility updates.
        var user=users.lockUser(owner);
        var p=publications.profile(owner);
        if(user==null || !available(p,user,publications.user(owner).eligibilityVersion())) throw missing();
        long count=publications.count(owner);
        var items=publications.visible(owner,size,(long)(page-1)*size).stream()
            .map(e -> {
                var item=versions.read(owner,e.experienceId());
                var source=sources.read(e.experienceId());
                var summary=source!=null && source.enabled() && source.contentVersion()==item.version()
                    ? sources.eligible(owner,e.experienceId(),item.version()) : null;
                var v=verifications.read(e.experienceId());
                var verified=v!=null && v.enabled() && v.contentVersion()==item.version()?verifications.eligible(owner,e.experienceId(),item.version(),v.requestId()):null;
                return PublicContent.from(projector.project(item,e.fieldMask() & ~16),summary,verified,publicAwards(owner,item,e.fieldMask()));
            }).toList();
        return new Page(p.publicId(),p.publicName(),items,count,page,size,summaries.visible(owner,p));
    }
    private boolean validAwardSelection(long owner,String id,long version,int count) {
        var items=awardVerifications.items(id);
        return items.size()==count && items.stream().allMatch(i->awardVerifications.eligible(owner,id,version,i.awardId(),i.requestId())!=null);
    }
    private java.util.List<PublicAward> publicAwards(long owner,com.competitionpartner.modules.resume.dto.ExperienceDtos.Item item,int mask) {
        if((mask & 16)==0)return java.util.List.of();
        var selected=awardVerifications.read(item.id());
        boolean disclose=selected!=null && selected.contentVersion()==item.version() && selected.selectedCount()>0 && selected.selectedCount()==awardVerifications.items(item.id()).size();
        return awards.read(item.id(),item.version()).stream().map(a->new PublicAward(a.name(),a.levelText(),a.awardedOn(),"USER_CLAIM",disclose?awardVerifications.published(owner,item.id(),item.version(),a.awardId()):null)).toList();
    }
    private EntryReceipt replay(PublicResumeMapper.EntryCommand command,String hash) {
        same(hash,command.requestHash());
        return new EntryReceipt(command.version(),command.contentVersion(),command.settingsVersion(),command.enabled(),command.recordedAt(),command.sourceSettingsVersion(),command.verificationSettingsVersion(),command.awardVerificationSettingsVersion());
    }
    private EntryReceipt receipt(PublicResumeMapper.Entry e) { return new EntryReceipt(e.version(),e.contentVersion(),e.settingsVersion(),e.enabled(),e.recordedAt(),e.sourceSettingsVersion(),e.verificationSettingsVersion(),e.awardVerificationSettingsVersion()); }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private static long next(long v) { if(v>=MAX) throw changed(); return v+1; }
    private static boolean version(Long v,long min) { return v!=null && v>=min && v<MAX; }
    private static boolean reference(Long v) { return v!=null && v>=1 && v<=MAX; }
    private static void key(String key) { if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw invalid(); }
    private static String hash(String value) { return PrivateEvidenceStore.digest(value.getBytes(StandardCharsets.UTF_8)); }
    private static void same(String actual,String expected) {
        if(!actual.equals(expected)) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于其他公开操作");
    }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"PUBLIC_RESUME_INVALID","请核对版本、公开名、策略和明确确认"); }
    private static ApiException changed() { return new ApiException(HttpStatus.CONFLICT,"PUBLIC_RESUME_CHANGED","公开页、经历或字段设置已变化，请重新读取并确认"); }
    private static ApiException age() { return new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启公开；仍可关闭授权"); }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"PUBLIC_RESUME_NOT_FOUND","未找到可访问的公开履历"); }
}
