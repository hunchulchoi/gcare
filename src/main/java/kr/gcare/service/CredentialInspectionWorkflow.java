package kr.gcare.service;

import java.util.Map;
import java.util.concurrent.Semaphore;
import kr.gcare.persistence.credential.CredentialInspection;
import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;

@Service
public class CredentialInspectionWorkflow {
 private final CredentialInspectionTransactions transactions;private final CredentialInspectionProbe probe;
 private final Semaphore capacity=new Semaphore(1);private final CredentialImageDerivatives derivatives;
 public CredentialInspectionWorkflow(CredentialInspectionTransactions transactions,CredentialInspectionProbe probe,CredentialImageDerivatives derivatives){this.transactions=transactions;this.probe=probe;this.derivatives=derivatives;}
 // Best effort after the CLEAN result is committed; a missing derivative is generated lazily on the first variant request.
 private void prepareDerivatives(String id){try{derivatives.ensure(id);}catch(RuntimeException ignored){}}
 public Map<String,Object> inspect(Authentication auth,String id,String key,long expected){
  if(!capacity.tryAcquire())throw new CredentialFailure(429,"CREDENTIAL_SCANNER_BUSY");
  try {
   CredentialInspection attempt=transactions.begin(auth,id,key,expected);if(attempt.isComplete())return transactions.view(attempt);
   CredentialInspectionProbe.Result result=null;String error=null;
   try {result=probe.inspectOwn(auth,id);}catch(CredentialFailure failure){error=failure.getCode();}catch(ConsentFailure failure){error="CREDENTIAL_ACCESS_CHANGED";}
   Map<String,Object> view=transactions.finish(auth,attempt.getInspectionId(),result,error);
   if("AV_PASSED".equals(view.get("outcome")))prepareDerivatives(id);
   return view;
  } finally {capacity.release();}
 }
}
