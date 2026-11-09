package com.tankarena;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;

/** Small version-independent preferences file; tests can supply a path inside their temporary directory. */
final class GamePreferences {
    private final Path path;
    private final Properties values=new Properties();
    GamePreferences() { this(Path.of(System.getProperty("tankarena.settings.file",Path.of(System.getProperty("user.home"),".tankarena","settings.properties").toString()))); }
    GamePreferences(Path path) {
        this.path=path;
        if(Files.exists(path,LinkOption.NOFOLLOW_LINKS))try(InputStream in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=in.readNBytes(16_385);
            if(bytes.length>16_384)throw new IOException("Settings exceed limit");
            values.load(new ByteArrayInputStream(bytes));
        } catch(IOException | IllegalArgumentException ex) {
            values.clear();PrivacyDiagnostics.report(PrivacyDiagnostics.Event.SETTINGS_READ_FAILED);
        }
    }
    boolean flag(String key,boolean fallback){return Boolean.parseBoolean(values.getProperty(key,Boolean.toString(fallback)));}
    String text(String key,String fallback){return values.getProperty(key,fallback);}
    double volume(String key) {
        try{double v=Double.parseDouble(values.getProperty(key,"0.7"));return Double.isFinite(v)?Math.max(0,Math.min(1,v)):0.7;}
        catch(NumberFormatException ex){return 0.7;}
    }
    synchronized void set(String key,Object value) {
        values.setProperty(key,value.toString());
        Path temporary=null;
        try{
            Path absolute=path.toAbsolutePath();Files.createDirectories(absolute.getParent());
            if(Files.isSymbolicLink(absolute))throw new IOException("Invalid settings file");
            if(Files.getFileStore(absolute.getParent()).supportsFileAttributeView("posix"))
                temporary=Files.createTempFile(absolute.getParent(),"settings-",".tmp",java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            else temporary=Files.createTempFile(absolute.getParent(),"settings-",".tmp");
            try(OutputStream out=Files.newOutputStream(temporary)){values.store(out,"Tank Arena preferences");}
            try{Files.move(temporary,absolute,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temporary,absolute,StandardCopyOption.REPLACE_EXISTING);}
        }catch(IOException | SecurityException ex){PrivacyDiagnostics.report(PrivacyDiagnostics.Event.SETTINGS_SAVE_FAILED);}
        finally { if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ex){PrivacyDiagnostics.report(PrivacyDiagnostics.Event.SETTINGS_SAVE_FAILED);} }
    }
}
