package kr.gcare.security;

import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;
import kr.gcare.service.CredentialFailure;
import static org.junit.Assert.*;

public class ClamavScannerTest {
 private MockEnvironment policy(int port){return new MockEnvironment().withProperty("gcare.credential.scanner.provider","CLAMAV")
  .withProperty("gcare.credential.scanner.host","127.0.0.1").withProperty("gcare.credential.scanner.port",String.valueOf(port))
  .withProperty("gcare.credential.scanner.transport","LOOPBACK_TCP").withProperty("gcare.credential.scanner.timeout-ms","1000");}
 private ClamavScanner.Outcome exchange(String reply,byte[] data) throws Exception {
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
   ExecutorService task=Executors.newSingleThreadExecutor();
   Future<byte[]> received=task.submit(()->{try(Socket client=server.accept()){
    DataInputStream input=new DataInputStream(client.getInputStream());byte[] command=new byte[10];input.readFully(command);
    assertArrayEquals("zINSTREAM\0".getBytes("US-ASCII"),command);
    ByteArrayOutputStream all=new ByteArrayOutputStream();int count;
    while((count=input.readInt())!=0){assertTrue(count>0&&count<=16384);byte[] part=new byte[count];input.readFully(part);all.write(part);}
    client.getOutputStream().write(reply.getBytes("US-ASCII"));client.getOutputStream().flush();return all.toByteArray();
   }});
   ClamavScanner scanner=new ClamavScanner(policy(server.getLocalPort()));
   try {ClamavScanner.Outcome result=scanner.scan(data);assertArrayEquals(data,received.get(2,TimeUnit.SECONDS));return result;}
   finally {scanner.destroy();task.shutdownNow();}
  }
 }
 @Test public void sendsChunkedInstreamWithoutFileNameAndPreservesBytes() throws Exception {
  byte[] data=new byte[40000];new Random(1).nextBytes(data);assertEquals(ClamavScanner.Outcome.MALWARE_NOT_FOUND,exchange("stream: OK\0",data));
 }
 @Test public void foundIsNotPassedAndUnknownRepliesFailClosed() throws Exception {
  assertEquals(ClamavScanner.Outcome.MALWARE_FOUND,exchange("stream: Synthetic-Signature FOUND\0",new byte[]{1,2,3}));
  assertEquals(503,assertThrows(CredentialFailure.class,()->exchange("stream: INSTREAM size limit exceeded ERROR\0",new byte[]{1})).getStatus());
  assertEquals(503,assertThrows(CredentialFailure.class,()->exchange("stream: OK",new byte[]{1})).getStatus());
 }
 @Test public void disabledOrRemotePlaintextConfigurationIsRejected() {
  ClamavScanner missing=new ClamavScanner(new MockEnvironment());
  try {assertEquals(503,assertThrows(CredentialFailure.class,()->missing.scan(new byte[]{1})).getStatus());}finally{missing.destroy();}
  ClamavScanner remote=new ClamavScanner(policy(3310).withProperty("gcare.credential.scanner.host","example.invalid"));
  try {assertEquals(503,assertThrows(CredentialFailure.class,()->remote.scan(new byte[]{1})).getStatus());}finally{remote.destroy();}
 }
 @Test public void blockedResponseHasBoundedDeadline() throws Exception {
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
   ExecutorService task=Executors.newSingleThreadExecutor();Future<?> waiter=task.submit(()->{try(Socket socket=server.accept()){
    while(socket.getInputStream().read()!=-1){ }
   }catch(IOException ignored){ }});
   ClamavScanner scanner=new ClamavScanner(policy(server.getLocalPort()).withProperty("gcare.credential.scanner.timeout-ms","100"));
   try {assertEquals(503,assertThrows(CredentialFailure.class,()->scanner.scan(new byte[]{1})).getStatus());waiter.get(2,TimeUnit.SECONDS);}
   finally {scanner.destroy();task.shutdownNow();}
  }
 }
}
