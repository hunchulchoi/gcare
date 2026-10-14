package kr.gcare.security;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.DisposableBean;
import kr.gcare.service.CredentialFailure;

public final class ClamavScanner implements DisposableBean {
 public enum Outcome { MALWARE_NOT_FOUND, MALWARE_FOUND }
 private final Environment environment;
 private final ScheduledExecutorService deadline=Executors.newSingleThreadScheduledExecutor(task->{Thread thread=new Thread(task,"gcare-scanner-deadline");thread.setDaemon(true);return thread;});
 public ClamavScanner(Environment environment){this.environment=environment;}
 public boolean isConfigured(){try{
  String host=environment.getProperty("gcare.credential.scanner.host"),transport=environment.getProperty("gcare.credential.scanner.transport");
  if(!"CLAMAV".equals(environment.getProperty("gcare.credential.scanner.provider"))||!literalAddress(host))return false;
  if(!"TLS".equals(transport)&&!("LOOPBACK_TCP".equals(transport)&&("127.0.0.1".equals(host)||"::1".equals(host))))return false;
  integer("gcare.credential.scanner.port",1,65535);integer("gcare.credential.scanner.timeout-ms",50,60000);return true;
 }catch(CredentialFailure ignored){return false;}}
 public Outcome scan(byte[] content) {
  String host=environment.getProperty("gcare.credential.scanner.host");
  String transport=environment.getProperty("gcare.credential.scanner.transport");
  if(!"CLAMAV".equals(environment.getProperty("gcare.credential.scanner.provider"))||!literalAddress(host))policyFailure();
  if(!"TLS".equals(transport)&&!("LOOPBACK_TCP".equals(transport)&&("127.0.0.1".equals(host)||"::1".equals(host))))policyFailure();
  int port=integer("gcare.credential.scanner.port",1,65535),timeout=integer("gcare.credential.scanner.timeout-ms",50,60000);
  if(content==null||content.length==0)throw new CredentialFailure(400,"EMPTY_CREDENTIAL_FILE");
  if(content.length>SensitiveFieldCipher.MAX_BINARY_BYTES)throw new CredentialFailure(413,"CREDENTIAL_FILE_TOO_LARGE");
  long started=System.nanoTime();
  try(Socket socket="TLS".equals(transport)?SSLSocketFactory.getDefault().createSocket():new Socket()) {
   ScheduledFuture<?> closer=deadline.schedule(()->{try{socket.close();}catch(IOException ignored){ }},timeout,TimeUnit.MILLISECONDS);
   try {
    socket.connect(new InetSocketAddress(InetAddress.getByName(host),port),timeout);socket.setSoTimeout(timeout);
    if(socket instanceof SSLSocket) {
     SSLSocket secure=(SSLSocket)socket;SSLParameters parameters=secure.getSSLParameters();parameters.setEndpointIdentificationAlgorithm("HTTPS");
     secure.setSSLParameters(parameters);secure.setEnabledProtocols(new String[]{"TLSv1.2"});secure.startHandshake();
    }
    DataOutputStream output=new DataOutputStream(socket.getOutputStream());output.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
    for(int offset=0;offset<content.length;offset+=16384){int length=Math.min(16384,content.length-offset);output.writeInt(length);output.write(content,offset,length);}
    output.writeInt(0);output.flush();
    InputStream input=socket.getInputStream();ByteArrayOutputStream response=new ByteArrayOutputStream();int value;
    while((value=input.read())!=0){if(value<0||value<32||value>126||response.size()>=1024)throw new IOException();response.write(value);}
    if(System.nanoTime()-started>TimeUnit.MILLISECONDS.toNanos(timeout))throw new IOException();
    String result=new String(response.toByteArray(),StandardCharsets.US_ASCII);
    if("stream: OK".equals(result))return Outcome.MALWARE_NOT_FOUND;
    if(result.startsWith("stream: ")&&result.endsWith(" FOUND")&&result.length()>14)return Outcome.MALWARE_FOUND;
    throw new IOException();
   } finally {closer.cancel(false);}
  } catch(IOException|IllegalArgumentException failure){throw new CredentialFailure(503,"CREDENTIAL_SCANNER_UNAVAILABLE");}
 }
 private boolean literalAddress(String value) {
  if(value==null)return false;
  if(value.contains(":"))return value.matches("[0-9A-Fa-f:]{2,39}");
  String[] parts=value.split("\\.",-1);if(parts.length!=4)return false;
  for(String part:parts)if(!part.matches("0|[1-9][0-9]{0,2}")||Integer.parseInt(part)>255)return false;return true;
 }
 private int integer(String key,int min,int max) {
  try {int value=Integer.parseInt(environment.getProperty(key));if(value<min||value>max)policyFailure();return value;}
  catch(NumberFormatException failure){policyFailure();return 0;}
 }
 private void policyFailure(){throw new CredentialFailure(503,"CREDENTIAL_SCANNER_POLICY_UNAVAILABLE");}
 @Override public void destroy(){deadline.shutdownNow();}
}
