package kr.gcare.persistence.demand;

import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name="gcare_demand_child_snapshot",uniqueConstraints=@UniqueConstraint(name="uk_demand_snapshot_child",columnNames={"demand_snapshot_id","child_id"}))
public class DemandChildSnapshot {
    @Id @Column(name="child_snapshot_id",length=36,updatable=false) private String childSnapshotId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="demand_snapshot_id",nullable=false,updatable=false) private CareDemandSnapshot demandSnapshot;
    // Keep the historical identity without a FK to the mutable child source.
    @Column(name="child_id",nullable=false,length=36,updatable=false) private String childId;
    @Lob @Column(name="child_payload",nullable=false,updatable=false) private String childPayload;
    protected DemandChildSnapshot() { }
    public DemandChildSnapshot(CareDemandSnapshot snapshot,String childId,String payload) {
        childSnapshotId=UUID.randomUUID().toString();demandSnapshot=snapshot;this.childId=childId;childPayload=payload;
    }
    public String getChildId(){return childId;}
    public String getChildPayload(){return childPayload;}
}
