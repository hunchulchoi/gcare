package kr.gcare.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class NavigationCatalog {
    private final AccessPolicy policy;
    private final Map<MemberRole, List<String>> menus = new EnumMap<>(MemberRole.class);
    private final Map<MemberRole, List<String[]>> headerGroups = new EnumMap<>(MemberRole.class);
    private final Map<MemberRole, List<String>> steps = new EnumMap<>(MemberRole.class);
    private final Map<String, String> descriptions = new LinkedHashMap<>();
    private final Map<String, String> icons = new LinkedHashMap<>();

    @Autowired public NavigationCatalog(AccessPolicy policy) {
        this.policy = policy;
        menus.put(MemberRole.USER, Arrays.asList("동의 관리", "돌봄·아이정보", "돌보미 찾기", "관심 돌보미", "신청 내역", "만족도·후기", "바우처 청구", "입금계좌 관리"));
        menus.put(MemberRole.CAREGIVER, Arrays.asList("동의 관리", "프로필·심사", "증빙 관리", "일정 캘린더", "받은 신청", "활동 실적"));
        menus.put(MemberRole.ADMIN, Arrays.asList("돌보미 심사", "심사 기준·공개 범위", "프로필 공개 범위", "돌보미 현황", "심사 만료자", "수요자 현황",
            "매칭 내역", "돌보미 일정", "활동 실적·만족도·후기", "바우처 지원 분류·금액규칙", "지원 대상자 명단", "바우처 청구 현황", "운영 통계·엑셀", "발송 템플릿 작성본", "발송 업무 이벤트", "알림 발송 이력", "동의 이력"));
        // Header main menu groups: first entry is the group label, the rest are menu names resolved through linksFor.
        headerGroups.put(MemberRole.USER, Arrays.asList(
            new String[] {"돌봄 신청", "아이정보 관리", "돌봄 수요 관리", "돌보미 찾기", "관심 돌보미", "신청 내역"},
            new String[] {"이용 후 관리", "만족도·후기", "바우처 청구", "입금계좌 관리"},
            new String[] {"내 정보", "동의 관리"}));
        headerGroups.put(MemberRole.CAREGIVER, Arrays.asList(
            new String[] {"활동 준비", "프로필·심사", "증빙 관리", "일정 캘린더"},
            new String[] {"돌봄 활동", "받은 신청", "활동 실적"},
            new String[] {"내 정보", "동의 관리"}));
        headerGroups.put(MemberRole.ADMIN, Arrays.asList(
            new String[] {"돌보미 관리", "돌보미 심사", "심사 기준·공개 범위", "프로필 공개 범위", "돌보미 현황", "심사 만료자", "돌보미 일정"},
            new String[] {"매칭·이용", "수요자 현황", "매칭 내역", "활동 실적·만족도·후기"},
            new String[] {"바우처", "바우처 지원 분류·금액규칙", "지원 대상자 명단", "바우처 청구 현황"},
            new String[] {"알림·통계", "발송 템플릿 작성본", "발송 업무 이벤트", "알림 발송 이력", "운영 통계·엑셀", "동의 이력"}));
        // Service home quick steps (the usual order of work for the role).
        steps.put(MemberRole.USER, Arrays.asList("동의 관리", "아이정보 관리", "돌봄 수요 관리", "돌보미 찾기", "신청 내역", "만족도·후기"));
        steps.put(MemberRole.CAREGIVER, Arrays.asList("프로필·심사", "증빙 관리", "일정 캘린더", "받은 신청", "활동 실적"));
        steps.put(MemberRole.ADMIN, Arrays.asList("돌보미 심사", "매칭 내역", "활동 실적·만족도·후기", "바우처 청구 현황", "운영 통계·엑셀"));
        String[][] text = {
            {"동의 관리", "개인정보 수집·이용 동의 항목과 변경 이력을 확인합니다."},
            {"아이정보 관리", "돌봄을 받을 자녀 정보를 등록하고 수정합니다."},
            {"돌봄 수요 관리", "원하는 일정·지역·돌봄 유형을 등록합니다."},
            {"돌보미 찾기", "조건에 맞는 돌보미를 찾아 매칭을 요청합니다."},
            {"관심 돌보미", "관심 돌보미로 저장한 목록을 봅니다."},
            {"신청 내역", "보낸 매칭 요청의 진행 상태를 확인합니다."},
            {"만족도·후기", "이용을 마친 돌봄의 만족도와 후기를 남깁니다."},
            {"바우처 청구", "후기를 마친 이용내역의 바우처를 청구합니다."},
            {"입금계좌 관리", "바우처 지급에 쓸 입금계좌를 등록합니다."},
            {"프로필·심사", "활동 프로필을 작성하고 심사 결과를 확인합니다."},
            {"증빙 관리", "자격·경력 등 증빙 파일을 제출합니다."},
            {"일정 캘린더", "활동 가능한 일정을 등록합니다."},
            {"받은 신청", "들어온 매칭 요청을 승인하거나 거절합니다."},
            {"활동 실적", "돌봄을 마친 뒤 활동 실적을 등록합니다."},
            {"돌보미 심사", "제출된 프로필과 증빙을 심사합니다."},
            {"심사 기준·공개 범위", "심사 항목과 기준을 관리합니다."},
            {"프로필 공개 범위", "이용자에게 공개할 프로필 항목을 정합니다."},
            {"돌보미 현황", "돌보미 회원과 활동 상태를 조회합니다."},
            {"심사 만료자", "승인 유효기간이 끝나가는 돌보미를 확인합니다."},
            {"돌보미 일정", "돌보미 일정과 변경 이력을 조회합니다."},
            {"수요자 현황", "이용자 회원과 돌봄 수요를 조회합니다."},
            {"매칭 내역", "전체 매칭 요청과 상태를 조회하고 정정합니다."},
            {"활동 실적·만족도·후기", "활동 실적과 만족도·후기를 검토합니다."},
            {"바우처 지원 분류·금액규칙", "바우처 지원 분류와 금액 규칙을 관리합니다."},
            {"지원 대상자 명단", "바우처 지원 대상자를 등록하고 관리합니다."},
            {"바우처 청구 현황", "바우처 청구를 심사하고 지급 상태를 관리합니다."},
            {"발송 템플릿 작성본", "알림 발송 문구를 작성합니다."},
            {"발송 업무 이벤트", "알림을 보내는 업무 이벤트를 확인합니다."},
            {"알림 발송 이력", "발송 결과와 재처리 내역을 조회합니다."},
            {"운영 통계·엑셀", "운영 지표를 조회하고 CSV로 내려받습니다."},
            {"동의 이력", "회원별 동의 현재 상태와 변경 이력을 조회합니다."}};
        for (String[] entry : text) descriptions.put(entry[0], entry[1]);
        // Decorative icon key per menu name; the icons template draws each key.
        String[][] iconKeys = {
            {"동의 관리", "consent"}, {"동의 이력", "consent"}, {"아이정보 관리", "child"}, {"돌봄 수요 관리", "demand"}, {"돌보미 찾기", "search"},
            {"관심 돌보미", "heart"}, {"신청 내역", "list"}, {"만족도·후기", "star"}, {"바우처 청구", "card"}, {"바우처 청구 현황", "card"},
            {"입금계좌 관리", "bank"}, {"프로필·심사", "profile"}, {"증빙 관리", "file"}, {"일정 캘린더", "calendar"}, {"돌보미 일정", "calendar"},
            {"받은 신청", "bell"}, {"활동 실적", "clipboard"}, {"돌보미 심사", "shield"}, {"심사 기준·공개 범위", "shield"}, {"프로필 공개 범위", "shield"},
            {"돌보미 현황", "people"}, {"수요자 현황", "people"}, {"심사 만료자", "calendar"}, {"매칭 내역", "list"}, {"활동 실적·만족도·후기", "star"},
            {"바우처 지원 분류·금액규칙", "card"}, {"지원 대상자 명단", "people"}, {"발송 템플릿 작성본", "mail"}, {"발송 업무 이벤트", "bell"},
            {"알림 발송 이력", "mail"}, {"운영 통계·엑셀", "chart"}};
        for (String[] entry : iconKeys) icons.put(entry[0], entry[1]);
    }

    public Map<String,String> linksFor(MemberRole role) {
        Map<String,String> links=new LinkedHashMap<>();
        if(role==MemberRole.ADMIN){
            links.put("동의 이력","/admin/consents");links.put("돌보미 심사","/admin/profile-submissions");
            links.put("심사 기준·공개 범위","/admin/review-categories");links.put("돌보미 일정","/admin/calendar");
            links.put("프로필 공개 범위","/admin/profile-visibility");
            links.put("바우처 지원 분류·금액규칙","/admin/voucher-categories");links.put("지원 대상자 명단","/admin/voucher-eligible-users");links.put("바우처 청구 현황","/admin/voucher-claims");links.put("발송 업무 이벤트","/admin/notification-events");
            links.put("발송 템플릿 작성본","/admin/notification-templates");
            links.put("매칭 내역","/admin/match-requests");
            links.put("활동 실적·만족도·후기","/admin/activity-reviews");
            links.put("알림 발송 이력","/admin/notification-dispatches");
            links.put("심사 만료자","/admin/review-expiries");
            links.put("운영 통계·엑셀","/admin/statistics");
            links.put("돌보미 현황","/admin/caregivers");links.put("수요자 현황","/admin/care-users");
        }else if(role==MemberRole.CAREGIVER){
            links.put("동의 관리","/account/consents");links.put("프로필·심사","/caregiver/profile");
            links.put("증빙 관리","/caregiver/credentials");links.put("일정 캘린더","/caregiver/calendar");
            links.put("받은 신청","/caregiver/match-requests");
            links.put("활동 실적","/caregiver/activity-reports");
        }else if(role==MemberRole.USER){
            links.put("동의 관리","/account/consents");
            links.put("아이정보 관리","/user/children");
            links.put("돌봄 수요 관리","/user/care-demands");
            links.put("돌보미 찾기","/user/caregivers");
            links.put("관심 돌보미","/user/favorite-caregivers");
            links.put("신청 내역","/user/match-requests");
            links.put("만족도·후기","/user/satisfaction-reviews");
            links.put("바우처 청구","/user/voucher-claims");
            links.put("입금계좌 관리","/user/voucher-account");
        }
        return Collections.unmodifiableMap(links);
    }

    public List<Map<String,Object>> sectionsFor(Authentication authentication){
        List<Map<String,Object>> result=new ArrayList<>();
        for(WorkspaceLink workspace:workspacesFor(authentication)){
            Map<String,Object> section=new LinkedHashMap<>();
            section.put("label",workspace.getLabel());section.put("path",workspace.getPath());
            section.put("menus",menusFor(workspace.role));section.put("menuLinks",linksFor(workspace.role));
            section.put("childManagement",workspace.role==MemberRole.USER);
            result.add(Collections.unmodifiableMap(section));
        }
        return Collections.unmodifiableList(result);
    }

    /** Grouped header menu for the signed-in roles: [{label, items:[{label, path, description}]}]. Empty for anonymous visitors. */
    public List<Map<String,Object>> headerMenusFor(Authentication authentication){
        List<Map<String,Object>> result=new ArrayList<>();
        if(authentication==null)return Collections.unmodifiableList(result);
        for(WorkspaceLink workspace:workspacesFor(authentication))result.addAll(groupsFor(workspace.role));
        return Collections.unmodifiableList(result);
    }

    /** Linked menus of one role grouped like the header menu, each with a one-line description. */
    public List<Map<String,Object>> groupsFor(MemberRole role){
        List<Map<String,Object>> result=new ArrayList<>();
        for(String[] group:headerGroups.get(role)){
            List<Map<String,String>> items=items(role,Arrays.asList(group).subList(1,group.length));
            if(items.isEmpty())continue;
            Map<String,Object> entry=new LinkedHashMap<>();entry.put("label",group[0]);entry.put("items",items);
            result.add(Collections.unmodifiableMap(entry));
        }
        return Collections.unmodifiableList(result);
    }

    /** The usual order of work for the role, shown as quick steps on the service home. */
    public List<Map<String,String>> stepsFor(MemberRole role){
        return items(role,steps.get(role));
    }

    /** Where a member lands after login: the only role's service home, or the account page for several roles. */
    public String homePathFor(Authentication authentication){
        List<WorkspaceLink> workspaces=workspacesFor(authentication);
        return workspaces.size()==1?workspaces.get(0).getPath():"/account";
    }

    private List<Map<String,String>> items(MemberRole role,List<String> names){
        Map<String,String> links=linksFor(role);
        List<Map<String,String>> items=new ArrayList<>();
        for(String name:names){
            String path=links.get(name);
            if(path==null)continue;
            Map<String,String> item=new LinkedHashMap<>();
            item.put("label",name);item.put("path",path);item.put("description",descriptions.getOrDefault(name,""));item.put("icon",iconFor(name));
            items.add(Collections.unmodifiableMap(item));
        }
        return Collections.unmodifiableList(items);
    }

    /** Decorative icon key for a menu name; a generic one when the name has none. */
    public String iconFor(String menu){
        return icons.getOrDefault(menu,"list");
    }

    /**
     * Breadcrumb trail below the home link: role service home, menu group, then the menu the path belongs to.
     * A path below a menu path (for example a detail page) matches the longest menu path and leaves "current" unset.
     * Entries are {label, path} with an empty path for the non-link group and current="true" on the exact page. Empty when no menu matches.
     */
    public List<Map<String,String>> trailFor(Authentication authentication,String path){
        if(authentication==null||path==null)return Collections.emptyList();
        WorkspaceLink bestWorkspace=null;String[] bestGroup=null;String bestName=null,bestPath="";
        for(WorkspaceLink workspace:workspacesFor(authentication)){
            Map<String,String> links=linksFor(workspace.role);
            for(String[] group:headerGroups.get(workspace.role))
                for(String name:Arrays.asList(group).subList(1,group.length)){
                    String linked=links.get(name);
                    if(linked==null||!(path.equals(linked)||path.startsWith(linked+"/"))||linked.length()<=bestPath.length())continue;
                    bestWorkspace=workspace;bestGroup=group;bestName=name;bestPath=linked;
                }
        }
        if(bestWorkspace==null)return Collections.emptyList();
        List<Map<String,String>> trail=new ArrayList<>();
        trail.add(crumb(bestWorkspace.getLabel()+" 서비스",bestWorkspace.getPath(),false));
        trail.add(crumb(bestGroup[0],"",false));
        trail.add(crumb(bestName,bestPath,path.equals(bestPath)));
        return Collections.unmodifiableList(trail);
    }

    private static Map<String,String> crumb(String label,String path,boolean current){
        Map<String,String> crumb=new LinkedHashMap<>();
        crumb.put("label",label);crumb.put("path",path);
        if(current)crumb.put("current","true");
        return Collections.unmodifiableMap(crumb);
    }

    public List<String> menusFor(MemberRole role) {
        List<String> entries = menus.get(role);
        return entries == null ? Collections.emptyList() : Collections.unmodifiableList(entries);
    }

    public List<WorkspaceLink> workspacesFor(Authentication authentication) {
        List<WorkspaceLink> result = new ArrayList<>();
        if (policy.hasRole(authentication, "USER")) result.add(new WorkspaceLink(MemberRole.USER,"이용자", "/user"));
        if (policy.hasRole(authentication, "CAREGIVER")) result.add(new WorkspaceLink(MemberRole.CAREGIVER,"돌보미", "/caregiver"));
        if (policy.hasRole(authentication, "ADMIN")) result.add(new WorkspaceLink(MemberRole.ADMIN,"관리자", "/admin"));
        return Collections.unmodifiableList(result);
    }

    public static final class WorkspaceLink {
        private final MemberRole role;
        private final String label;
        private final String path;
        public WorkspaceLink(MemberRole role,String label, String path) { this.role=role;this.label = label; this.path = path; }
        public String getLabel() { return label; }
        public String getPath() { return path; }
    }
}
