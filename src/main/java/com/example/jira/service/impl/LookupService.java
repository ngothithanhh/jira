package com.example.jira.service.impl;

import com.example.jira.dto.LookupData.*;
import com.example.jira.enums.PermissionName;
import com.example.jira.repository.ProjectRepository;
import com.example.jira.security.GlobalSecurity;
import com.example.jira.security.ProjectSecurity;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class LookupService {
    private final NamedParameterJdbcTemplate jdbc;
    private final ProjectRepository projects;
    private final ProjectSecurity security;
    private final GlobalSecurity global;
    private static final RowMapper<Option> OPTION=(rs,n)->new Option(rs.getInt("id"),rs.getString("label"),rs.getString("description"),rs.getString("state"));

    /**
     * Tìm project cho bộ chọn. Actor lấy từ JWT; selectedId là projects.project_id đã chọn, không phải actor.
     * Admin thấy mọi project; người khác chỉ thấy project mình làm lead hoặc có membership.
     * Chỉ đọc projects/project_members, phân trang ngay tại DB; ID đã chọn ngoài quyền không trả về.
     */
    public Page projects(Request request) {
        if (!"ALL".equals(request.getState())) throw badState();
        var params=new MapSqlParameterSource("actor",global.currentUserId());
        String scope=global.isSystemAdmin()?"true":"(p.lead_user_id=:actor OR EXISTS(SELECT 1 FROM project_members m WHERE m.project_id=p.project_id AND m.user_id=:actor))";
        return page(request,"projects p",scope,"p.project_id","p.project_key||' · '||p.project_name","p.project_key","NULL::text","p.project_name||' '||p.project_key","p.project_id",params);
    }

    /**
     * projectId thuộc projects trên URL; kind chỉ thuộc whitelist members/boards/sprints của controller.
     * Kiểm tồn tại và VIEW_PROJECT trước đọc tên đối tượng để không lộ danh sách của dự án khác.
     * selectedId thuộc users/boards/sprints theo kind, luôn ghép với phạm vi project và state.
     * Không ghi DB; thiếu quyền trả403, thiếu project trả404; giá trị được chọn không còn hợp lệ trả selected=null.
     */
    public Page scoped(int projectId,String kind,Request request) {
        projects.findById(projectId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Không tìm thấy dự án"));
        security.requirePermission(projectId,PermissionName.VIEW_PROJECT);
        var params=new MapSqlParameterSource("project",projectId);
        // Mỗi nhánh dùng cột SQL cố định; keyword/ID/pagination luôn là bind parameter.
        return switch(kind) {
            case "members" -> {
                if(!"ALL".equals(request.getState())) throw badState();
                yield page(request,"project_members m JOIN users u ON u.user_id=m.user_id","m.project_id=:project","u.user_id","coalesce(nullif(u.full_name,''),u.username)","'@'||u.username||' · '||u.email","NULL::text","coalesce(u.full_name,'')||' '||u.username||' '||u.email","u.user_id",params);
            }
            case "boards" -> {
                if(!"ALL".equals(request.getState())) throw badState();
                yield page(request,"boards b","b.project_id=:project AND b.board_type='SCRUM'","b.board_id","b.board_name","'Scrum board'","NULL::text","b.board_name","b.board_id",params);
            }
            case "sprints" -> {
                String state=switch(request.getState()) {case "OPEN"->" AND s.state IN ('FUTURE','ACTIVE')";case "STARTED"->" AND s.state IN ('ACTIVE','CLOSED')";case "FUTURE"->" AND s.state='FUTURE'";default->"";};
                yield page(request,"sprints s","s.project_id=:project"+state,"s.sprint_id","s.sprint_name","CASE s.state WHEN 'ACTIVE' THEN 'Đang diễn ra' WHEN 'CLOSED' THEN 'Đã đóng' ELSE 'Chưa bắt đầu' END","s.state","s.sprint_name","CASE s.state WHEN 'ACTIVE' THEN 0 WHEN 'FUTURE' THEN 1 ELSE 2 END,s.sprint_id DESC",params);
            }
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Không có bộ chọn này");
        };
    }

    /**
     * Dùng sau khi caller lập scope đã kiểm quyền. Tìm chữ thường, coi %/_/! là ký tự người dùng gõ.
     * Count và page dùng cùng điều kiện; selected đọc riêng trong scope để giữ nhãn khi đổi trang/từ khóa.
     * LIMIT/OFFSET giới hạn tải về; không kéo toàn bộ entity/quan hệ JPA hoặc ghi bảng nào.
     */
    private Page page(Request request,String from,String scope,String id,String label,String description,String state,String search,String order,MapSqlParameterSource params) {
        String keyword=request.getKeyword()==null?"":request.getKeyword().trim().toLowerCase(Locale.ROOT);
        params.addValue("keyword","%"+keyword.replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        params.addValue("limit",request.getSize()).addValue("offset",request.getPage()*request.getSize());
        String where=" FROM "+from+" WHERE "+scope+" AND lower("+search+") LIKE :keyword ESCAPE '!'";
        String select="SELECT "+id+" AS id,"+label+" AS label,"+description+" AS description,"+state+" AS state";
        long total=jdbc.queryForObject("SELECT count(*)"+where,params,Long.class);
        var items=jdbc.query(select+where+" ORDER BY "+order+" LIMIT :limit OFFSET :offset",params,OPTION);
        Option selected=null;
        if(request.getSelectedId()!=null) {
            params.addValue("selected",request.getSelectedId());
            var pinned=jdbc.query(select+" FROM "+from+" WHERE "+scope+" AND "+id+"=:selected",params,OPTION);
            if(!pinned.isEmpty()) selected=pinned.get(0);
        }
        return new Page(items,request.getPage(),request.getSize(),total,(int)((total+request.getSize()-1)/request.getSize()),selected);
    }

    /** Filter trạng thái chỉ dùng cho sprint; loại khác nhận filter này thì dừng400 thay vì bỏ qua âm thầm. */
    private ResponseStatusException badState() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Bộ lọc trạng thái không hợp lệ cho đối tượng này"); }
}
