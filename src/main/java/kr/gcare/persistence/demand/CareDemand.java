package kr.gcare.persistence.demand;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.child.Child;

@Entity
@Table(name="gcare_care_demand",uniqueConstraints=@UniqueConstraint(name="uk_demand_create_request",columnNames={"member_id","create_request_key"}))
public class CareDemand {
    @Id @Column(name="demand_id",length=36) private String demandId;
    @Column(name="member_id",nullable=false,length=255) private String memberId;
    @Column(name="create_request_key",nullable=false,length=36) private String createRequestKey;
    @Lob @Column(name="address_detail_enc") private byte[] addressDetail;
    @Column(name="region_code",length=64) private String regionCode;
    @Column(name="preferred_pool",length=64) private String preferredPool;
    @Column(name="contactable_time",length=128) private String contactableTime;
    @Column(name="care_type",length=64) private String careType;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="care_start_at") private Date careStartAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="care_end_at") private Date careEndAt;
    @Column(name="multi_child_care") private Boolean multiChildCare;
    @Column(name="cctv_present") private Boolean cctvPresent;
    @Column(name="write_status",nullable=false,length=16) private String writeStatus;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
    @ManyToMany
    @JoinTable(name="gcare_demand_child",joinColumns=@JoinColumn(name="demand_id"),inverseJoinColumns=@JoinColumn(name="child_id"),
        uniqueConstraints=@UniqueConstraint(name="uk_demand_child",columnNames={"demand_id","child_id"}))
    private Set<Child> children=new LinkedHashSet<>();
    protected CareDemand() { }
    public CareDemand(String memberId,String requestKey) {
        demandId=UUID.randomUUID().toString();this.memberId=memberId;createRequestKey=requestKey;createdAt=new Date();
    }
    public void replace(byte[] address,String region,String pool,String contact,String type,Long start,Long end,
            Boolean multi,Boolean cctv,String status,Set<Child> selected) {
        addressDetail=address==null?null:address.clone();regionCode=region;preferredPool=pool;contactableTime=contact;careType=type;
        careStartAt=start==null?null:new Date(start);careEndAt=end==null?null:new Date(end);
        multiChildCare=multi;cctvPresent=cctv;writeStatus=status;children.clear();children.addAll(selected);updatedAt=new Date();
    }
    public void archive() { archivedAt=new Date();updatedAt=new Date(archivedAt.getTime()); }
    public String getDemandId(){return demandId;}
    public String getMemberId(){return memberId;}
    public byte[] getAddressDetail(){return addressDetail==null?null:addressDetail.clone();}
    public String getRegionCode(){return regionCode;}
    public String getPreferredPool(){return preferredPool;}
    public String getContactableTime(){return contactableTime;}
    public String getCareType(){return careType;}
    public Long getCareStartAt(){return careStartAt==null?null:careStartAt.getTime();}
    public Long getCareEndAt(){return careEndAt==null?null:careEndAt.getTime();}
    public Boolean getMultiChildCare(){return multiChildCare;}
    public Boolean getCctvPresent(){return cctvPresent;}
    public String getWriteStatus(){return writeStatus;}
    public Long getRevision(){return revision;}
    public boolean isArchived(){return archivedAt!=null;}
    public Set<Child> getChildren(){return Collections.unmodifiableSet(children);}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
}
