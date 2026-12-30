package com.competitionpartner.modules.resume.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PublicResumeMapper {
    record User(long eligibilityVersion) {}
    record Profile(String publicId,String publicName,long version,long generation,long eligibilityVersion,boolean enabled,Instant recordedAt) {}
    record ProfileCommand(String requestHash,String publicId,long version,long generation,boolean enabled,Instant recordedAt) {}
    record Entry(long version,long profileGeneration,long eligibilityVersion,long contentVersion,long settingsVersion,int fieldMask,boolean enabled,Instant recordedAt,long sourceSettingsVersion,long verificationSettingsVersion,long awardVerificationSettingsVersion) {}
    record EntryCommand(String requestHash,long version,long contentVersion,long settingsVersion,boolean enabled,Instant recordedAt,long sourceSettingsVersion,long verificationSettingsVersion,long awardVerificationSettingsVersion) {}
    record VisibleEntry(String experienceId,int fieldMask) {}

    @Select("SELECT resume_eligibility_version AS eligibility_version FROM users WHERE id=#{owner}")
    User user(long owner);
    @Select("SELECT owner_id FROM public_resume_profiles WHERE public_id=#{id}") Long owner(String id);
    @Select("SELECT public_id,public_name,version,generation,eligibility_version,enabled,recorded_at FROM public_resume_profiles WHERE owner_id=#{owner}")
    Profile profile(long owner);
    @Insert("INSERT INTO public_resume_profiles(owner_id,public_id,public_name,version,generation,eligibility_version,enabled,recorded_at) VALUES(#{owner},#{p.publicId},#{p.publicName},#{p.version},#{p.generation},#{p.eligibilityVersion},#{p.enabled},#{p.recordedAt}) ON DUPLICATE KEY UPDATE public_name=#{p.publicName},version=#{p.version},generation=#{p.generation},eligibility_version=#{p.eligibilityVersion},enabled=#{p.enabled},recorded_at=#{p.recordedAt}")
    void saveProfile(@Param("owner") long owner,@Param("p") Profile profile);
    @Select("SELECT request_hash,public_id,result_version AS version,generation,enabled,recorded_at FROM public_resume_profile_commands WHERE owner_id=#{owner} AND request_key=#{key}")
    ProfileCommand profileCommand(@Param("owner") long owner,@Param("key") String key);
    @Insert("INSERT INTO public_resume_profile_commands(owner_id,request_key,request_hash,public_id,public_name,result_version,generation,eligibility_version,enabled,consent_accepted,policy_version,recorded_at) VALUES(#{owner},#{key},#{hash},#{p.publicId},#{p.publicName},#{p.version},#{p.generation},#{p.eligibilityVersion},#{p.enabled},#{consent},'PUBLIC_RESUME_V1',#{p.recordedAt})")
    void rememberProfile(@Param("owner") long owner,@Param("key") String key,@Param("hash") String hash,@Param("p") Profile profile,@Param("consent") boolean consent);

    @Select("SELECT version,profile_generation,eligibility_version,revision_no AS content_version,settings_version,field_mask,enabled,recorded_at,source_settings_version,verification_settings_version,award_verification_settings_version FROM public_resume_entries WHERE experience_id=#{id}")
    Entry entry(String id);
    @Insert("INSERT INTO public_resume_entries(experience_id,owner_id,version,profile_generation,eligibility_version,revision_no,settings_version,field_mask,enabled,recorded_at,source_settings_version,verification_settings_version,award_verification_settings_version) VALUES(#{id},#{owner},#{e.version},#{e.profileGeneration},#{e.eligibilityVersion},#{e.contentVersion},#{e.settingsVersion},#{e.fieldMask},#{e.enabled},#{e.recordedAt},#{e.sourceSettingsVersion},#{e.verificationSettingsVersion},#{e.awardVerificationSettingsVersion}) ON DUPLICATE KEY UPDATE version=#{e.version},profile_generation=#{e.profileGeneration},eligibility_version=#{e.eligibilityVersion},revision_no=#{e.contentVersion},settings_version=#{e.settingsVersion},field_mask=#{e.fieldMask},enabled=#{e.enabled},recorded_at=#{e.recordedAt},source_settings_version=#{e.sourceSettingsVersion},verification_settings_version=#{e.verificationSettingsVersion},award_verification_settings_version=#{e.awardVerificationSettingsVersion}")
    void saveEntry(@Param("owner") long owner,@Param("id") String id,@Param("e") Entry entry);
    @Select("SELECT request_hash,result_version AS version,revision_no AS content_version,settings_version,enabled,recorded_at,source_settings_version,verification_settings_version,award_verification_settings_version FROM public_resume_entry_commands WHERE experience_id=#{id} AND request_key=#{key}")
    EntryCommand entryCommand(@Param("id") String id,@Param("key") String key);
    @Insert("INSERT INTO public_resume_entry_commands(experience_id,request_key,request_hash,result_version,profile_generation,eligibility_version,revision_no,settings_version,field_mask,enabled,consent_accepted,policy_version,recorded_at,source_settings_version,verification_settings_version,award_verification_settings_version) VALUES(#{id},#{key},#{hash},#{e.version},#{e.profileGeneration},#{e.eligibilityVersion},#{e.contentVersion},#{e.settingsVersion},#{e.fieldMask},#{e.enabled},#{consent},'PUBLIC_RESUME_V1',#{e.recordedAt},#{e.sourceSettingsVersion},#{e.verificationSettingsVersion},#{e.awardVerificationSettingsVersion})")
    void rememberEntry(@Param("id") String id,@Param("key") String key,@Param("hash") String hash,@Param("e") Entry entry,@Param("consent") boolean consent);

    String VISIBLE="""
        FROM public_resume_entries p
        JOIN public_resume_profiles r ON r.owner_id=p.owner_id AND r.enabled=1
        JOIN users u ON u.id=p.owner_id AND u.status='ACTIVE' AND u.age_band='ADULT'
        JOIN experiences e ON e.id=p.experience_id AND e.owner_id=p.owner_id AND e.version=p.revision_no
        JOIN experience_publication_settings s ON s.experience_id=p.experience_id AND s.owner_id=p.owner_id
          AND s.enabled=1 AND s.version=p.settings_version AND s.revision_no=p.revision_no AND s.field_mask=p.field_mask
        LEFT JOIN experience_source_settings ss ON ss.experience_id=p.experience_id AND ss.owner_id=p.owner_id
        LEFT JOIN experience_verification_settings vs ON vs.experience_id=p.experience_id AND vs.owner_id=p.owner_id
        LEFT JOIN experience_award_verification_settings av ON av.experience_id=p.experience_id AND av.owner_id=p.owner_id
        WHERE p.owner_id=#{owner} AND p.enabled=1 AND p.profile_generation=r.generation
          AND COALESCE(av.version,0)=p.award_verification_settings_version
          AND (av.experience_id IS NULL OR av.revision_no=p.revision_no OR av.selected_count=0)
          AND COALESCE(vs.version,0)=p.verification_settings_version
          AND (vs.experience_id IS NULL OR vs.revision_no=p.revision_no OR vs.enabled=0)
          AND COALESCE(ss.version,0)=p.source_settings_version
          AND (ss.experience_id IS NULL OR ss.revision_no=p.revision_no OR ss.enabled=0)
          AND r.eligibility_version=u.resume_eligibility_version AND p.eligibility_version=u.resume_eligibility_version
        """;
    @Select("SELECT COUNT(*) "+VISIBLE) long count(long owner);
    @Select("SELECT p.experience_id,p.field_mask "+VISIBLE+" ORDER BY p.recorded_at DESC,p.experience_id LIMIT #{size} OFFSET #{offset}")
    List<VisibleEntry> visible(@Param("owner") long owner,@Param("size") int size,@Param("offset") long offset);
}
