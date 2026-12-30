package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import java.io.IOException;
import java.nio.file.*;
import java.util.HexFormat;
import java.security.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
@Component
public class PrivateEvidenceStore {
    private final Path root;
    private final boolean enabled;
    public PrivateEvidenceStore(Environment env,@Value("${app.evidence.local-root:${EVIDENCE_LOCAL_ROOT:../.local/private-evidence}}") String directory){
        enabled=env.acceptsProfiles(Profiles.of("local"));root=Path.of(directory).toAbsolutePath().normalize();
    }
    public void requireEnabled(){if(!enabled)throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"EVIDENCE_STORAGE_UNAVAILABLE","私有材料存储尚未配置");}
    private Path path(String id)throws IOException{
        ExperienceAwardService.validateAwardId(id);requireEnabled();Files.createDirectories(root);
        if(Files.isSymbolicLink(root)||!root.toRealPath().equals(root))throw new IOException("Unsafe evidence root");
        return root.resolve(id+".bin");
    }
    public void write(String id,byte[] bytes)throws IOException{
        Path p=path(id);var created=Files.newOutputStream(p,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
        try(var output=created){output.write(bytes);}
        catch(IOException e){Files.deleteIfExists(p);throw e;}
    }
    public byte[] read(String id,long length,String hash)throws IOException{
        Path p=path(id);
        if(Files.isSymbolicLink(p)||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)!=length||length>EvidenceContent.MAX_BYTES)throw new IOException("Evidence unavailable");
        byte[] bytes;try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(EvidenceContent.MAX_BYTES+1);}
        if(bytes.length!=length||!digest(bytes).equals(hash))throw new IOException("Evidence integrity mismatch");return bytes;
    }
    public void rollback(String id)throws IOException{Files.deleteIfExists(path(id));}
    public static String digest(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
