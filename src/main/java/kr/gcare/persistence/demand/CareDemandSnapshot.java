package kr.gcare.persistence.demand;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name="gcare_care_demand_snapshot",uniqueConstraints=@UniqueConstraint(name="uk_demand_snapshot_no",columnNames={"demand_id","snapshot_no"}))
public class CareDemandSnapshot {
    @Id @Column(name="demand_snapshot_id",length=36,updatable=false) private String demandSnapshotId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="demand_id",nullable=false,updatable=false) private CareDemand demand;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(name="snapshot_no",nullable=false,updatable=false) private long snapshotNo;
    @Column(name="source_revision",nullable=false,updatable=false) private long sourceRevision;
    @Lob @Column(name="condition_payload",nullable=false,updatable=false) private String conditionPayload;
    @Lob @Column(name="address_detail_enc",updatable=false) private byte[] addressDetail;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="captured_at",nullable=false,updatable=false) private Date capturedAt;
    protected CareDemandSnapshot() { }
    public CareDemandSnapshot(String id,CareDemand demand,long number,String payload,byte[] address) {
        demandSnapshotId=id;this.demand=demand;memberId=demand.getMemberId();snapshotNo=number;
        sourceRevision=demand.getRevision();conditionPayload=payload;addressDetail=address==null?null:address.clone();capturedAt=new Date();
    }
    public static String newId(){return UUID.randomUUID().toString();}
    public String getDemandSnapshotId(){return demandSnapshotId;}
    public String getDemandId(){return demand.getDemandId();}
    public String getMemberId(){return memberId;}
    public long getSnapshotNo(){return snapshotNo;}
    public long getSourceRevision(){return sourceRevision;}
    public String getConditionPayload(){return conditionPayload;}
    public byte[] getAddressDetail(){return addressDetail==null?null:addressDetail.clone();}
    public Date getCapturedAt(){return new Date(capturedAt.getTime());}
}
