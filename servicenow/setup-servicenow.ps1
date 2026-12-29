$ErrorActionPreference = "Stop"

# Auto-load .env if SERVICENOW_* variables are not already exported in the session
if (-not $env:SERVICENOW_INSTANCE_URL -or -not $env:SERVICENOW_USERNAME -or -not $env:SERVICENOW_PASSWORD) {
    $repoRoot = Split-Path -Parent $PSScriptRoot
    $envPath = Join-Path $repoRoot ".env"
    if (Test-Path $envPath) {
        Get-Content $envPath | ForEach-Object {
            if ($_ -match '^\s*([^#=]+)=(.*)$') {
                Set-Item "env:$($matches[1].Trim())" $matches[2].Trim()
            }
        }
    }
}

if (-not $env:SERVICENOW_INSTANCE_URL -or -not $env:SERVICENOW_USERNAME -or -not $env:SERVICENOW_PASSWORD) {
    throw "Set SERVICENOW_INSTANCE_URL, SERVICENOW_USERNAME, and SERVICENOW_PASSWORD in .env or environment first."
}

$base = $env:SERVICENOW_INSTANCE_URL.TrimEnd('/')
$pair = "$($env:SERVICENOW_USERNAME):$($env:SERVICENOW_PASSWORD)"
$b64 = [Convert]::ToBase64String([System.Text.Encoding]::ASCII.GetBytes($pair))
$hdr = @{ Authorization = "Basic $b64"; Accept = "application/json"; "Content-Type" = "application/json" }

function Invoke-SnGet($path) {
    Invoke-RestMethod -Uri "$base$path" -Headers $hdr -Method Get
}

function Invoke-SnPost($path, $bodyObj) {
    $json = $bodyObj | ConvertTo-Json -Depth 8 -Compress
    Invoke-RestMethod -Uri "$base$path" -Headers $hdr -Method Post -Body ([System.Text.Encoding]::UTF8.GetBytes($json))
}

function Invoke-SnPatch($path, $bodyObj) {
    $json = $bodyObj | ConvertTo-Json -Depth 8 -Compress
    Invoke-RestMethod -Uri "$base$path" -Headers $hdr -Method Patch -Body ([System.Text.Encoding]::UTF8.GetBytes($json))
}

function Invoke-SnDelete($path) {
    Invoke-RestMethod -Uri "$base$path" -Headers $hdr -Method Delete | Out-Null
}

function Ensure-Role($name, $desc) {
    $q = [uri]::EscapeDataString("name=$name")
    $res = (Invoke-SnGet "/api/now/table/sys_user_role?sysparm_query=$q&sysparm_fields=sys_id,name&sysparm_limit=1").result
    if ($res.Count -gt 0) { return $res[0].sys_id }
    return (Invoke-SnPost "/api/now/table/sys_user_role" @{ name = $name; description = $desc }).result.sys_id
}

function Ensure-Group($name, $desc) {
    $q = [uri]::EscapeDataString("name=$name")
    $res = (Invoke-SnGet "/api/now/table/sys_user_group?sysparm_query=$q&sysparm_fields=sys_id,name,description,active&sysparm_limit=1").result
    if ($res.Count -gt 0) {
        $g = $res[0]
        if ($g.active -ne "true" -or [string]::IsNullOrWhiteSpace($g.description)) {
            Invoke-SnPatch "/api/now/table/sys_user_group/$($g.sys_id)" @{ active = "true"; description = $desc } | Out-Null
        }
        return $g.sys_id
    }
    return (Invoke-SnPost "/api/now/table/sys_user_group" @{ name = $name; description = $desc; active = "true" }).result.sys_id
}

function Ensure-GroupRole($groupId, $roleId) {
    $q = [uri]::EscapeDataString("group=$groupId^role=$roleId")
    $res = (Invoke-SnGet "/api/now/table/sys_group_has_role?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    if ($res.Count -eq 0) {
        Invoke-SnPost "/api/now/table/sys_group_has_role" @{ group = $groupId; role = $roleId } | Out-Null
    }
}

function Ensure-UserRole($userId, $roleId) {
    $q = [uri]::EscapeDataString("user=$userId^role=$roleId")
    $res = (Invoke-SnGet "/api/now/table/sys_user_has_role?sysparm_query=$q&sysparm_fields=sys_id,state&sysparm_limit=1").result
    if ($res.Count -eq 0) {
        Invoke-SnPost "/api/now/table/sys_user_has_role" @{ user = $userId; role = $roleId; state = "active" } | Out-Null
    } elseif ($res[0].state -ne "active") {
        Invoke-SnPatch "/api/now/table/sys_user_has_role/$($res[0].sys_id)" @{ state = "active" } | Out-Null
    }
}

function Ensure-UserGroup($userId, $groupId) {
    $q = [uri]::EscapeDataString("user=$userId^group=$groupId")
    $res = (Invoke-SnGet "/api/now/table/sys_user_grmember?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    if ($res.Count -eq 0) {
        Invoke-SnPost "/api/now/table/sys_user_grmember" @{ user = $userId; group = $groupId } | Out-Null
    }
}

function Ensure-Property($name, $value, $type, $desc) {
    $q = [uri]::EscapeDataString("name=$name")
    $res = (Invoke-SnGet "/api/now/table/sys_properties?sysparm_query=$q&sysparm_fields=sys_id,value&sysparm_limit=1").result
    if ($res.Count -eq 0) {
        Invoke-SnPost "/api/now/table/sys_properties" @{
            name = $name; value = $value; type = $type; description = $desc
        } | Out-Null
    }
}

function Ensure-DictionaryField($tableName, $element, $internalType, $label, $maxLength, $referenceTable = $null) {
    $q = [uri]::EscapeDataString("name=$tableName^element=$element")
    $res = (Invoke-SnGet "/api/now/table/sys_dictionary?sysparm_query=$q&sysparm_fields=sys_id,element&sysparm_limit=1").result
    if ($res.Count -gt 0) {
        return $res[0].sys_id
    }
    $payload = @{
        name          = $tableName
        element       = $element
        internal_type = $internalType
        column_label  = $label
        active        = "true"
    }
    if ($maxLength) { $payload.max_length = "$maxLength" }
    if ($referenceTable) { $payload.reference = $referenceTable }
    return (Invoke-SnPost "/api/now/table/sys_dictionary" $payload).result.sys_id
}

function Ensure-Choice($tableName, $element, $value, $label, $seq) {
    $q = [uri]::EscapeDataString("name=$tableName^element=$element^value=$value^language=en")
    $res = (Invoke-SnGet "/api/now/table/sys_choice?sysparm_query=$q&sysparm_fields=sys_id,inactive,label&sysparm_limit=1").result
    if ($res.Count -gt 0) {
        if ($res[0].inactive -eq "true" -or $res[0].label -ne $label) {
            Invoke-SnPatch "/api/now/table/sys_choice/$($res[0].sys_id)" @{ inactive = "false"; label = $label; sequence = "$seq" } | Out-Null
        }
        return
    }
    Invoke-SnPost "/api/now/table/sys_choice" @{
        name = $tableName; element = $element; value = $value; label = $label; sequence = "$seq"; language = "en"; inactive = "false"
    } | Out-Null
}

function Ensure-AssignmentRule($name, $order, $condition, $groupId) {
    $q = [uri]::EscapeDataString("name=$name^table=incident")
    $res = (Invoke-SnGet "/api/now/table/sysrule_assignment?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    $body = @{
        name      = $name
        table     = "incident"
        order     = "$order"
        condition = $condition
        group     = $groupId
        active    = "true"
    }
    if ($res.Count -gt 0) {
        Invoke-SnPatch "/api/now/table/sysrule_assignment/$($res[0].sys_id)" $body | Out-Null
        return $res[0].sys_id
    }
    return (Invoke-SnPost "/api/now/table/sysrule_assignment" $body).result.sys_id
}

function Ensure-Event($eventName, $tableName, $desc) {
    $q = [uri]::EscapeDataString("event_name=$eventName")
    $res = (Invoke-SnGet "/api/now/table/sysevent_register?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    if ($res.Count -eq 0) {
        Invoke-SnPost "/api/now/table/sysevent_register" @{
            event_name = $eventName; table = $tableName; description = $desc; fired_by = "ICC Command Business Rules"
        } | Out-Null
    }
}

function Ensure-BusinessRule($name, $collection, $when, $order, $insert, $update, $scriptBody, $filterCondition = "", $condition = "") {
    $q = [uri]::EscapeDataString("name=$name^collection=$collection")
    $res = (Invoke-SnGet "/api/now/table/sys_script?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    $body = @{
        name             = $name
        collection       = $collection
        when             = $when
        order            = "$order"
        action_insert    = $insert
        action_update    = $update
        active           = "true"
        filter_condition = $filterCondition
        condition        = $condition
        script           = $scriptBody
    }
    if ($res.Count -gt 0) {
        Invoke-SnPatch "/api/now/table/sys_script/$($res[0].sys_id)" $body | Out-Null
        return $res[0].sys_id
    }
    return (Invoke-SnPost "/api/now/table/sys_script" $body).result.sys_id
}

Write-Output "=== Configuring ServiceNow Instance: $base ==="

# 1. Roles
Write-Output "1. Ensuring ServiceNow roles..."
$roles = @{
    itil                      = Ensure-Role "itil" "ITIL technician role for incident handling"
    major_incident_manager    = Ensure-Role "major_incident_manager" "Major Incident Manager for ICC declaration and command"
    problem_manager           = Ensure-Role "problem_manager" "Problem Manager for RCA and corrective actions"
    sn_incident_read          = Ensure-Role "sn_incident_read" "Read incidents raised by caller"
    catalog                   = Ensure-Role "catalog" "Service Catalog access"
    snc_basic_auth_api_access = Ensure-Role "snc_basic_auth_api_access" "REST API basic authentication"
}
$roles | ConvertTo-Json -Compress | Write-Output

# 2. Deactivate duplicate 'Applications' group if present so RBAC directory stays clean
Write-Output "2. Cleaning duplicate groups and ensuring 6 canonical ICC groups & role grants..."
$dupApps = (Invoke-SnGet "/api/now/table/sys_user_group?sysparm_query=name=Applications^active=true&sysparm_fields=sys_id,name").result
foreach ($d in $dupApps) {
    $members = (Invoke-SnGet "/api/now/table/sys_user_grmember?sysparm_query=group=$($d.sys_id)&sysparm_fields=sys_id").result
    foreach ($m in $members) {
        Invoke-SnDelete "/api/now/table/sys_user_grmember/$($m.sys_id)"
    }
    Invoke-SnPatch "/api/now/table/sys_user_group/$($d.sys_id)" @{ active = "false"; description = "Deactivated duplicate Applications group" } | Out-Null
    Write-Output "Deactivated duplicate group Applications ($($d.sys_id))."
}

$groups = @{
    ServiceDesk = Ensure-Group "Service Desk"       "First line service desk support"
    Network     = Ensure-Group "Network"            "Network and connectivity engineering"
    Database    = Ensure-Group "Database"           "Database infrastructure and data services"
    Application = Ensure-Group "Application"        "Application Support Group for ICC"
    Employee    = Ensure-Group "Employee_ICC"       "ICC employee self-service users (minimum 1 role)"
    AdminIcc    = Ensure-Group "Administration_ICC" "ICC executive command, Major Incident & Problem management"
}
$groups | ConvertTo-Json -Compress | Write-Output

Ensure-GroupRole $groups.ServiceDesk $roles.itil
Ensure-GroupRole $groups.Network     $roles.itil
Ensure-GroupRole $groups.Database    $roles.itil
Ensure-GroupRole $groups.Application $roles.itil
Ensure-GroupRole $groups.Employee    $roles.sn_incident_read
Ensure-GroupRole $groups.Employee    $roles.catalog
Ensure-GroupRole $groups.AdminIcc    $roles.itil
Ensure-GroupRole $groups.AdminIcc    $roles.major_incident_manager
Ensure-GroupRole $groups.AdminIcc    $roles.problem_manager

# 3. 7 Canonical ICC Users (matches existing @icc.com users cleanly, avoids duplicates)
Write-Output "3. Ensuring 7 ICC users, passwords, memberships, and snc_basic_auth_api_access..."
$userSpecs = @(
    @{ first = "Vinod";  last = "Kumar";       name = "Vinod Kumar";        email = "vinod@icc.com";  group = $groups.Application },
    @{ first = "Sachin"; last = "Suryavanshi"; name = "Sachin Suryavanshi"; email = "sachin@icc.com"; group = $groups.Database },
    @{ first = "Rohan";  last = "Mehta";       name = "Rohan Mehta";        email = "rohan@icc.com";  group = $groups.Employee },
    @{ first = "Ananya"; last = "Iyer";        name = "Ananya Iyer";        email = "ananya@icc.com"; group = $groups.Employee },
    @{ first = "Sai";    last = "Vivek";       name = "Sai Vivek";          email = "sai@icc.com";    group = $groups.Network },
    @{ first = "Priya";  last = "Nair";        name = "Priya Nair";         email = "priya@icc.com";  group = $groups.ServiceDesk },
    @{ first = "Mohit";  last = "Bali";        name = "Mohit Bali";         email = "mohit@icc.com";  group = $groups.AdminIcc }
)

foreach ($spec in $userSpecs) {
    $q = [uri]::EscapeDataString("email=$($spec.email)^ORuser_name=$($spec.email)")
    $existing = (Invoke-SnGet "/api/now/table/sys_user?sysparm_query=$q&sysparm_fields=sys_id,user_name,email&sysparm_limit=1").result
    $userBody = @{
        user_name              = $spec.email
        first_name             = $spec.first
        last_name              = $spec.last
        name                   = $spec.name
        email                  = $spec.email
        user_password          = "iccDemo@2026"
        active                 = "true"
        locked_out             = "false"
        web_service_access_only = "false"
    }
    if ($existing.Count -gt 0) {
        $uid = $existing[0].sys_id
        Invoke-SnPatch "/api/now/table/sys_user/$uid`?sysparm_input_display_value=true" $userBody | Out-Null
    } else {
        $uid = (Invoke-SnPost "/api/now/table/sys_user?sysparm_input_display_value=true" $userBody).result.sys_id
    }
    Ensure-UserGroup $uid $spec.group
    Ensure-UserRole $uid $roles.snc_basic_auth_api_access
    $ub64 = [Convert]::ToBase64String([System.Text.Encoding]::ASCII.GetBytes("$($spec.email):iccDemo@2026"))
    $check = Invoke-RestMethod -Uri "$base/api/now/table/sys_user?sysparm_query=sys_id=$uid&sysparm_fields=sys_id,email&sysparm_limit=1" -Headers @{ Authorization = "Basic $ub64"; Accept = "application/json" }
    if ($check.result.Count -eq 1) {
        Write-Output "   [OK] $($spec.email) ($uid) authenticated"
    } else {
        throw "Authentication check failed for $($spec.email)"
    }
}

# 4. System Property & Custom Dictionary Columns / Choices
Write-Output "4. Ensuring Major Incident & Problem custom schema (sys_dictionary, sys_choice, sys_properties)..."
Ensure-Property "icc.major_incident.seq" "0" "integer" "Sequential counter for ICC Major Incident numbers (MI-XXXX)"

Ensure-DictionaryField "incident" "u_major_incident_state"   "string"          "Major Incident State"    40   | Out-Null
Ensure-DictionaryField "incident" "u_major_incident_number"  "string"          "Major Incident Number"   40   | Out-Null
Ensure-DictionaryField "incident" "u_major_proposed_by"      "reference"       "Major Proposed By"       $null "sys_user" | Out-Null
Ensure-DictionaryField "incident" "u_major_proposed_at"      "glide_date_time" "Major Proposed At"       $null | Out-Null
Ensure-DictionaryField "incident" "u_major_proposal_reason"  "string"          "Major Proposal Reason"   1000 | Out-Null
Ensure-DictionaryField "incident" "u_major_rejection_reason" "string"          "Major Rejection Reason"  1000 | Out-Null
Ensure-DictionaryField "incident" "u_major_reviewed_by"      "reference"       "Major Reviewed By"       $null "sys_user" | Out-Null
Ensure-DictionaryField "incident" "u_major_reviewed_at"      "glide_date_time" "Major Reviewed At"       $null | Out-Null
Ensure-DictionaryField "incident" "u_major_commander"        "reference"       "Major Commander"         $null "sys_user" | Out-Null
Ensure-DictionaryField "incident" "u_major_declared_by"      "reference"       "Major Declared By"       $null "sys_user" | Out-Null
Ensure-DictionaryField "incident" "u_major_declared_at"      "glide_date_time" "Major Declared At"       $null | Out-Null
Ensure-DictionaryField "incident" "u_major_impact_summary"   "string"          "Major Impact Summary"    1000 | Out-Null
Ensure-DictionaryField "incident" "u_problem"                "reference"       "ICC Problem"             $null "problem" | Out-Null
Ensure-DictionaryField "problem"  "u_root_cause_category"    "string"          "Root Cause Category"     120  | Out-Null

Ensure-Choice "incident" "u_major_incident_state" "PROPOSED"   "Proposed"   10
Ensure-Choice "incident" "u_major_incident_state" "DECLARED"   "Declared"   20
Ensure-Choice "incident" "u_major_incident_state" "MITIGATING" "Mitigating" 30
Ensure-Choice "incident" "u_major_incident_state" "RESOLVED"   "Resolved"   40
Ensure-Choice "incident" "u_major_incident_state" "CLOSED"     "Closed"     50

$rcaCats = @("Configuration", "Hardware Failure", "Software Bug", "Capacity", "Network", "Human Error", "Third-Party")
for ($i = 0; $i -lt $rcaCats.Count; $i++) {
    Ensure-Choice "problem" "u_root_cause_category" $rcaCats[$i] $rcaCats[$i] (($i + 1) * 10)
}

# 5. Category Auto-Routing Assignment Rules
Write-Output "5. Ensuring Category Auto-Routing Assignment Rules (sysrule_assignment)..."
Ensure-AssignmentRule "ICC Auto-Route: Network"      100 "category=network^assignment_groupISEMPTY^EQ" $groups.Network | Out-Null
Ensure-AssignmentRule "ICC Auto-Route: Database"     110 "category=database^assignment_groupISEMPTY^EQ" $groups.Database | Out-Null
Ensure-AssignmentRule "ICC Auto-Route: Application"  120 "categoryINsoftware,internal_applications,cloud_services,collaboration_tools^assignment_groupISEMPTY^EQ" $groups.Application | Out-Null
Ensure-AssignmentRule "ICC Auto-Route: Service Desk" 130 "categoryNOT INnetwork,database,software,internal_applications,cloud_services,collaboration_tools^assignment_groupISEMPTY^EQ" $groups.ServiceDesk | Out-Null

# 6. Events & Email Notifications
Write-Output "6. Ensuring ServiceNow events and notifications..."
Ensure-Event "icc.incident.updated"       "incident" "Fired when an ICC-managed incident is inserted or updated"
Ensure-Event "icc.major_incident.proposed" "incident" "Fired when an incident is proposed for Major Incident review"
Ensure-Event "icc.major_incident.rejected" "incident" "Fired when a Major Incident proposal is rejected"
Ensure-Event "icc.major_incident.updated"  "incident" "Fired when a Major Incident changes status"
Ensure-Event "icc.problem.updated"        "problem"  "Fired when an ICC-managed problem is inserted or updated"

function Ensure-Notification($name, $tableName, $eventName, $recipientUsers, $subject, $bodyHtml) {
    $q = [uri]::EscapeDataString("name=$name")
    $res = (Invoke-SnGet "/api/now/table/sysevent_email_action?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    $body = @{
        name              = $name
        collection        = $tableName
        event_name        = $eventName
        generation_type   = "event"
        active            = "true"
        recipient_users   = $recipientUsers
        subject           = $subject
        message_html      = $bodyHtml
    }
    if ($res.Count -gt 0) {
        Invoke-SnPatch "/api/now/table/sysevent_email_action/$($res[0].sys_id)" $body | Out-Null
    } else {
        Invoke-SnPost "/api/now/table/sysevent_email_action" $body | Out-Null
    }
}

$mohitId = ((Invoke-SnGet "/api/now/table/sys_user?sysparm_query=email=mohit@icc.com&sysparm_fields=sys_id&sysparm_limit=1").result[0]).sys_id
Ensure-Notification "ICC Major Incident Proposal Alert" "incident" "icc.major_incident.proposed" $mohitId `
    'Major Incident Review Requested: ${number}' `
    '<p>Incident <b>${number}</b> (${short_description}) requires Major Incident Manager review in ICC Command.</p>'

# 7. Synchronous & Async Business Rules
Write-Output "7. Ensuring ICC Business Rules (sys_script)..."

$lifecycleScript = @'
(function executeRule(current, previous /*null when async*/) {
    var curState = String(current.getValue('state') || '');
    if (current.isNewRecord()) {
        if (curState === '6' && current.resolved_at.nil()) {
            current.setValue('resolved_at', new GlideDateTime().getValue());
        }
        return;
    }
    if (!previous) { return; }

    var prevState = String(previous.getValue('state') || '');
    var stateChanged = (curState !== prevState);

    if (prevState === '7' || prevState === '8') {
        var onlyProblemLink = current.u_problem.changes()
            && !stateChanged
            && !current.short_description.changes()
            && !current.description.changes()
            && !current.impact.changes()
            && !current.urgency.changes()
            && !current.comments.changes()
            && !current.work_notes.changes();
        if (!onlyProblemLink) {
            gs.addErrorMessage('Closed or Canceled incidents cannot be modified or reopened.');
            current.setAbortAction(true);
            return;
        }
    }

    if (current.assignment_group.changes() && !current.assigned_to.changes()) {
        current.setValue('assigned_to', '');
    }

    if (stateChanged && prevState === '6') {
        if (curState !== '2' && curState !== '7') {
            gs.addErrorMessage('Resolved incidents can only be Reopened to In Progress (2) or Closed (7).');
            current.setAbortAction(true);
            return;
        }
        if (curState === '2') {
            var reasonComment = String(current.comments || '').trim();
            var reasonNote = String(current.work_notes || '').trim();
            if (!reasonComment && !reasonNote) {
                gs.addErrorMessage('A comment or work note reason is required to reopen a Resolved incident.');
                current.setAbortAction(true);
                return;
            }
            current.setValue('resolved_at', '');
            current.setValue('resolved_by', '');
        }
    }

    if (stateChanged && curState === '6') {
        var notes = String(current.getValue('close_notes') || '').trim();
        if (!notes) {
            gs.addErrorMessage('Resolution notes (close_notes) are required before resolving an incident.');
            current.setAbortAction(true);
            return;
        }
        if (current.resolved_at.nil()) {
            current.setValue('resolved_at', new GlideDateTime().getValue());
        }
    }

    if (stateChanged && curState === '7') {
        if (prevState !== '6') {
            gs.addErrorMessage('Incidents can only be Closed after they are Resolved (state 6).');
            current.setAbortAction(true);
            return;
        }
        var closeNotes = String(current.getValue('close_notes') || '').trim();
        if (!closeNotes) {
            gs.addErrorMessage('Resolution notes are required before closing an incident.');
            current.setAbortAction(true);
            return;
        }
        if (current.closed_at.nil()) {
            current.setValue('closed_at', new GlideDateTime().getValue());
        }
    }
})(current, previous);
'@
Ensure-BusinessRule "ICC Incident Lifecycle Guard" "incident" "before" 50 "true" "true" $lifecycleScript | Out-Null

$miWorkflowScript = @'
(function executeRule(current, previous /*null when async*/) {
    var prevMi = (previous && !current.isNewRecord())
        ? String(previous.getValue('u_major_incident_state') || '').trim().toUpperCase()
        : '';
    var curMi = String(current.getValue('u_major_incident_state') || '').trim().toUpperCase();
    if (!prevMi && !curMi) { return; }

    function nextMiNumber() {
        var raw = parseInt(gs.getProperty('icc.major_incident.seq', '0'), 10);
        if (isNaN(raw)) { raw = 0; }
        var next = raw + 1;
        gs.setProperty('icc.major_incident.seq', String(next));
        var padded = ('0000' + next).slice(-4);
        return 'MI-' + padded;
    }

    if (prevMi === curMi) {
        if (curMi === 'CLOSED' && !current.u_problem.changes() && (current.short_description.changes() || current.u_major_impact_summary.changes())) {
            gs.addErrorMessage('Closed Major Incidents cannot be modified.');
            current.setAbortAction(true);
        }
        return;
    }

    var incState = String(current.getValue('state') || '');
    var nowUtc = new GlideDateTime().getValue();

    if (prevMi === '' && curMi === 'PROPOSED') {
        if (incState !== '2') {
            gs.addErrorMessage('Only In Progress incidents (state 2) can be proposed as Major Incidents.');
            current.setAbortAction(true);
            return;
        }
        if (!String(current.getValue('u_major_proposal_reason') || '').trim()) {
            gs.addErrorMessage('Major Incident proposal justification is required.');
            current.setAbortAction(true);
            return;
        }
        if (current.u_major_proposed_by.nil()) { current.setValue('u_major_proposed_by', gs.getUserID()); }
        if (current.u_major_proposed_at.nil()) { current.setValue('u_major_proposed_at', nowUtc); }
        gs.eventQueue('icc.major_incident.proposed', current, current.getValue('number'), 'PROPOSED');
        return;
    }

    if (prevMi === 'PROPOSED' && curMi === 'DECLARED') {
        var propBy = String(current.getValue('u_major_proposed_by') || '');
        var revBy = String(current.getValue('u_major_reviewed_by') || gs.getUserID() || '');
        if (propBy && revBy && propBy === revBy) {
            gs.addErrorMessage('Proposer cannot self-approve their own Major Incident proposal.');
            current.setAbortAction(true);
            return;
        }
        if (!String(current.getValue('u_major_incident_number') || '').trim()) {
            current.setValue('u_major_incident_number', nextMiNumber());
        }
        if (current.u_major_reviewed_by.nil()) { current.setValue('u_major_reviewed_by', revBy); }
        if (current.u_major_reviewed_at.nil()) { current.setValue('u_major_reviewed_at', nowUtc); }
        if (current.u_major_declared_by.nil()) { current.setValue('u_major_declared_by', revBy); }
        if (current.u_major_declared_at.nil()) { current.setValue('u_major_declared_at', nowUtc); }
        if (current.u_major_commander.nil()) {
            current.setValue('u_major_commander', !current.assigned_to.nil() ? current.getValue('assigned_to') : revBy);
        }
        if (!String(current.getValue('u_major_impact_summary') || '').trim()) {
            current.setValue('u_major_impact_summary',
                String(current.getValue('u_major_proposal_reason') || current.getValue('short_description') || 'Major Incident'));
        }
        if (!String(current.work_notes || '').trim()) {
            current.work_notes = '[MI-TIMELINE][STATUS_CHANGE] Approved and declared ' + current.getValue('u_major_incident_number');
        }
        gs.eventQueue('icc.major_incident.updated', current, current.getValue('u_major_incident_number'), 'DECLARED');
        return;
    }

    if (prevMi === 'PROPOSED' && curMi === '') {
        if (!String(current.getValue('u_major_rejection_reason') || '').trim()) {
            gs.addErrorMessage('Major Incident rejection reason is required.');
            current.setAbortAction(true);
            return;
        }
        if (current.u_major_reviewed_at.nil()) { current.setValue('u_major_reviewed_at', nowUtc); }
        current.setValue('u_major_incident_number', '');
        current.setValue('state', '2');
        gs.eventQueue('icc.major_incident.rejected', current, current.getValue('number'), current.getValue('u_major_rejection_reason'));
        return;
    }

    if (prevMi === '' && curMi === 'DECLARED') {
        if (String(current.getValue('priority') || '') !== '1') {
            gs.addErrorMessage('Direct Major Incident declaration requires a Priority 1 incident.');
            current.setAbortAction(true);
            return;
        }
        if (!String(current.getValue('u_major_incident_number') || '').trim()) {
            current.setValue('u_major_incident_number', nextMiNumber());
        }
        if (current.u_major_declared_by.nil()) { current.setValue('u_major_declared_by', gs.getUserID()); }
        if (current.u_major_declared_at.nil()) { current.setValue('u_major_declared_at', nowUtc); }
        if (current.u_major_commander.nil()) {
            current.setValue('u_major_commander', !current.assigned_to.nil() ? current.getValue('assigned_to') : gs.getUserID());
        }
        gs.eventQueue('icc.major_incident.updated', current, current.getValue('u_major_incident_number'), 'DECLARED');
        return;
    }

    if (prevMi === 'DECLARED' && curMi === 'MITIGATING') {
        if (!String(current.work_notes || '').trim()) {
            current.work_notes = '[MI-TIMELINE][STATUS_CHANGE] Status moved from DECLARED to MITIGATING';
        }
        gs.eventQueue('icc.major_incident.updated', current, current.getValue('u_major_incident_number'), 'MITIGATING');
        return;
    }

    if (prevMi === 'MITIGATING' && curMi === 'RESOLVED') {
        current.setValue('state', '6');
        if (current.resolved_at.nil()) { current.setValue('resolved_at', nowUtc); }
        if (current.close_code.nil()) { current.setValue('close_code', 'Workaround provided'); }
        if (!String(current.getValue('close_notes') || '').trim()) {
            current.setValue('close_notes', String(current.getValue('u_major_impact_summary') || 'Major Incident resolved'));
        }
        if (!String(current.work_notes || '').trim()) {
            current.work_notes = '[MI-TIMELINE][STATUS_CHANGE] Status moved from MITIGATING to RESOLVED';
        }
        gs.eventQueue('icc.major_incident.updated', current, current.getValue('u_major_incident_number'), 'RESOLVED');
        return;
    }

    if (prevMi === 'RESOLVED' && curMi === 'CLOSED') {
        current.setValue('state', '7');
        if (current.closed_at.nil()) { current.setValue('closed_at', nowUtc); }
        if (!String(current.work_notes || '').trim()) {
            current.work_notes = '[MI-TIMELINE][STATUS_CHANGE] Status moved from RESOLVED to CLOSED';
        }
        gs.eventQueue('icc.major_incident.updated', current, current.getValue('u_major_incident_number'), 'CLOSED');
        return;
    }

    gs.addErrorMessage('Invalid Major Incident state transition from ' + (prevMi || 'NONE') + ' to ' + curMi + '.');
    current.setAbortAction(true);
})(current, previous);
'@
Ensure-BusinessRule "ICC Major Incident Workflow" "incident" "before" 60 "true" "true" $miWorkflowScript | Out-Null

$p1AlertScript = @'
(function executeRule(current, previous /*null when async*/) {
    if (String(current.getValue('priority') || '') === '1'
            && !String(current.getValue('u_major_incident_state') || '').trim()
            && !String(current.getValue('u_major_rejection_reason') || '').trim()) {
        gs.eventQueue('icc.major_incident.proposed', current, current.getValue('number'), 'P1_ALERT');
    }
})(current, previous);
'@
Ensure-BusinessRule "ICC P1 Critical Escalation Alert" "incident" "after" 90 "true" "true" $p1AlertScript "priority=1^u_major_incident_stateISEMPTY^EQ" | Out-Null

$problemGuardScript = @'
(function executeRule(current, previous /*null when async*/) {
    if (current.isNewRecord() || !previous) { return; }
    var prevState = String(previous.getValue('state') || '');
    var curState = String(current.getValue('state') || '');
    if (prevState === '107') {
        gs.addErrorMessage('Closed Problems (107) are final and cannot be modified.');
        current.setAbortAction(true);
        return;
    }
    if (prevState === curState) { return; }

    var allowed = {
        '101': '102',
        '102': '103',
        '103': '104',
        '104': '106',
        '106': '107'
    };
    if (allowed[prevState] !== curState) {
        gs.addErrorMessage('Invalid Problem state transition from ' + prevState + ' to ' + curState
            + '. Required flow: New (101) -> Assess (102) -> Root Cause Analysis (103) -> Fix in Progress (104) -> Resolved (106) -> Closed (107).');
        current.setAbortAction(true);
        return;
    }

    if (curState === '104' || curState === '106' || curState === '107') {
        var rcaText = String(current.getValue('cause_notes') || '').replace(/<[^>]*>/g, '').trim();
        if (!rcaText) {
            gs.addErrorMessage('Root Cause Analysis (cause_notes) is required before moving Problem to state ' + curState + '.');
            current.setAbortAction(true);
            return;
        }
    }

    if (curState === '106' || curState === '107') {
        var pt = new GlideRecord('problem_task');
        pt.addQuery('problem', current.getUniqueValue());
        pt.addQuery('state', '!=', '157');
        pt.query();
        if (pt.hasNext()) {
            gs.addErrorMessage('All corrective action tasks (problem_task) must be Closed (157) before resolving or closing the Problem.');
            current.setAbortAction(true);
            return;
        }
    }
})(current, previous);
'@
Ensure-BusinessRule "ICC Problem and RCA Workflow Guard" "problem" "before" 50 "false" "true" $problemGuardScript | Out-Null

$incWebhookScript = @'
(function executeRule(current, previous /*null when async*/) {
    gs.eventQueue('icc.incident.updated', current, current.getValue('number'), current.getValue('state'));
    var webhookUrl = String(gs.getProperty('icc.webhook.url', '') || '').trim();
    if (!webhookUrl) { return; }
    try {
        var req = new sn_ws.RESTMessageV2();
        req.setEndpoint(webhookUrl);
        req.setHttpMethod('POST');
        req.setRequestHeader('Content-Type', 'application/json');
        var secret = String(gs.getProperty('icc.webhook.secret', '') || '').trim();
        if (secret) { req.setRequestHeader('X-ICC-Webhook-Secret', secret); }
        req.setRequestBody(JSON.stringify({
            sys_id: current.getUniqueValue(),
            number: current.getValue('number'),
            state: current.getValue('state'),
            u_major_incident_state: current.getValue('u_major_incident_state')
        }));
        req.execute();
    } catch (ex) {
        gs.warn('ICC Outbound Sync Webhook error: ' + ex);
    }
})(current, previous);
'@
Ensure-BusinessRule "ICC Outbound Sync Event and Webhook" "incident" "async" 200 "true" "true" $incWebhookScript | Out-Null

$prbWebhookScript = @'
(function executeRule(current, previous /*null when async*/) {
    gs.eventQueue('icc.problem.updated', current, current.getValue('number'), current.getValue('state'));
    var webhookUrl = String(gs.getProperty('icc.problem.webhook.url', '') || '').trim();
    if (!webhookUrl) { return; }
    try {
        var req = new sn_ws.RESTMessageV2();
        req.setEndpoint(webhookUrl);
        req.setHttpMethod('POST');
        req.setRequestHeader('Content-Type', 'application/json');
        req.setRequestBody(JSON.stringify({
            sys_id: current.getUniqueValue(),
            number: current.getValue('number'),
            state: current.getValue('state')
        }));
        req.execute();
    } catch (ex) {
        gs.warn('ICC Problem Outbound Sync Webhook error: ' + ex);
    }
})(current, previous);
'@
Ensure-BusinessRule "ICC Problem Outbound Event and Webhook" "problem" "async" 200 "true" "true" $prbWebhookScript | Out-Null

# 8. Scripted REST API 'ICC Problem Workflow'
Write-Output "8. Ensuring Scripted REST API 'ICC Problem Workflow' (service_id=icc_problem)..."
$wsExisting = (Invoke-SnGet "/api/now/table/sys_ws_definition?sysparm_query=service_id=icc_problem&sysparm_fields=sys_id,name,base_uri,active&sysparm_limit=1").result
if ($wsExisting.Count -gt 0) {
    $wsId = $wsExisting[0].sys_id
    $wsBaseUri = $wsExisting[0].base_uri
    Invoke-SnPatch "/api/now/table/sys_ws_definition/$wsId" @{ name = "ICC Problem Workflow"; active = "true" } | Out-Null
} else {
    $wsCreated = (Invoke-SnPost "/api/now/table/sys_ws_definition" @{
        name        = "ICC Problem Workflow"
        service_id  = "icc_problem"
        short_description = "Native ServiceNow workflow transitions for ICC Problems and Problem Tasks"
        active      = "true"
        is_default  = "false"
    }).result
    $wsId = $wsCreated.sys_id
    $wsBaseUri = $wsCreated.base_uri
}
Write-Output "   Scripted REST API sys_id=$wsId, base_uri=$wsBaseUri"

function Ensure-WsOperation($wsDefId, $name, $method, $relPath, $scriptBody) {
    $q = [uri]::EscapeDataString("web_service_definition=$wsDefId^http_method=$method^relative_path=$relPath")
    $res = (Invoke-SnGet "/api/now/table/sys_ws_operation?sysparm_query=$q&sysparm_fields=sys_id&sysparm_limit=1").result
    $body = @{
        web_service_definition = $wsDefId
        name                   = $name
        http_method            = $method
        relative_path          = $relPath
        active                 = "true"
        requires_authentication = "true"
        requires_acl_authorization = "false"
        operation_script       = $scriptBody
    }
    if ($res.Count -gt 0) {
        Invoke-SnPatch "/api/now/table/sys_ws_operation/$($res[0].sys_id)" $body | Out-Null
    } else {
        Invoke-SnPost "/api/now/table/sys_ws_operation" $body | Out-Null
    }
}

$prbTransitionOp = @'
(function process(/*RESTAPIRequest*/ request, /*RESTAPIResponse*/ response) {
    var sysId = String(request.pathParams.sysId || '').trim();
    var payload = (request.body && request.body.data) ? request.body.data : {};
    var targetState = String(payload.state || '').trim();
    if (!sysId || !targetState) {
        response.setStatus(400);
        response.setBody({ error: { message: 'Missing problem sysId or target state', detail: 'Both sysId path param and state body field are required.' } });
        return;
    }

    var gr = new GlideRecord('problem');
    if (!gr.get(sysId)) {
        response.setStatus(404);
        response.setBody({ error: { message: 'Problem not found', detail: 'Problem ' + sysId + ' not found.' } });
        return;
    }

    if (payload.assigned_to && String(payload.assigned_to).trim()) {
        gr.setValue('assigned_to', String(payload.assigned_to).trim());
    } else if (gr.assigned_to.nil() && targetState !== '101') {
        gr.setValue('assigned_to', gs.getUserID());
    }

    if (payload.work_notes && String(payload.work_notes).trim()) {
        gr.work_notes = String(payload.work_notes).trim();
    }

    if ((targetState === '106' || targetState === '107') && gr.resolution_code.nil()) {
        gr.setValue('resolution_code', 'fix_applied');
    }
    gr.setValue('state', targetState);

    var ok = gr.update();
    if (!ok) {
        var detail = '';
        var errs = gs.getErrorMessages();
        if (errs && errs.size() > 0) { detail = String(errs.get(0)); }
        if (!detail && gr.getLastErrorMessage()) { detail = String(gr.getLastErrorMessage()); }
        if (!detail) { detail = 'Problem state transition rejected by ServiceNow workflow'; }
        response.setStatus(409);
        response.setBody({ error: { message: detail, detail: detail } });
        return;
    }

    response.setStatus(200);
    response.setBody({
        result: {
            sys_id: gr.getUniqueValue(),
            number: gr.getValue('number'),
            state: gr.getValue('state')
        }
    });
})(request, response);
'@

$taskTransitionOp = @'
(function process(/*RESTAPIRequest*/ request, /*RESTAPIResponse*/ response) {
    var sysId = String(request.pathParams.sysId || '').trim();
    var payload = (request.body && request.body.data) ? request.body.data : {};
    var targetState = String(payload.state || '').trim();
    if (!sysId || !targetState) {
        response.setStatus(400);
        response.setBody({ error: { message: 'Missing task sysId or target state', detail: 'Both sysId path param and state body field are required.' } });
        return;
    }

    var gr = new GlideRecord('problem_task');
    if (!gr.get(sysId)) {
        response.setStatus(404);
        response.setBody({ error: { message: 'Problem task not found', detail: 'Problem task ' + sysId + ' not found.' } });
        return;
    }

    var curState = String(gr.getValue('state') || '');
    if (curState === '157' && targetState !== '157') {
        response.setStatus(409);
        response.setBody({ error: { message: 'Closed corrective action tasks cannot be reopened', detail: 'Closed corrective action tasks cannot be reopened.' } });
        return;
    }

    if (gr.assigned_to.nil() && targetState !== '151') {
        var prbGr = gr.problem.getRefRecord();
        var fallbackUser = (prbGr && !prbGr.assigned_to.nil()) ? prbGr.getValue('assigned_to') : gs.getUserID();
        gr.setValue('assigned_to', fallbackUser);
    }

    function applyTaskStep(stepState) {
        if (stepState === '157') {
            if (gr.close_code.nil()) {
                gr.setValue('close_code', String(payload.close_code || 'completed'));
            }
            if (payload.close_notes && String(payload.close_notes).trim()) {
                gr.setValue('close_notes', String(payload.close_notes).trim());
            } else if (gr.close_notes.nil()) {
                gr.setValue('close_notes', 'Completed via ICC Command');
            }
        }
        gr.setValue('state', stepState);
        return gr.update();
    }

    var ok = true;
    if (targetState === '157' && (curState === '151' || curState === '152' || curState === '154')) {
        if (curState === '151') {
            ok = applyTaskStep('152');
            if (ok) { curState = String(gr.getValue('state') || '152'); }
        }
        if (ok && curState === '152') {
            ok = applyTaskStep('154');
            if (ok) { curState = String(gr.getValue('state') || '154'); }
        }
        if (ok) {
            ok = applyTaskStep('157');
        }
    } else if (targetState === '154' && curState === '151') {
        ok = applyTaskStep('152');
        if (ok) { ok = applyTaskStep('154'); }
    } else {
        if (payload.close_notes && String(payload.close_notes).trim()) {
            gr.setValue('close_notes', String(payload.close_notes).trim());
        }
        ok = applyTaskStep(targetState);
    }

    if (!ok) {
        var detail = '';
        var errs = gs.getErrorMessages();
        if (errs && errs.size() > 0) { detail = String(errs.get(0)); }
        if (!detail && gr.getLastErrorMessage()) { detail = String(gr.getLastErrorMessage()); }
        if (!detail) { detail = 'Problem task transition rejected by ServiceNow workflow'; }
        response.setStatus(409);
        response.setBody({ error: { message: detail, detail: detail } });
        return;
    }

    response.setStatus(200);
    response.setBody({
        result: {
            sys_id: gr.getUniqueValue(),
            number: gr.getValue('number'),
            state: gr.getValue('state')
        }
    });
})(request, response);
'@

Ensure-WsOperation $wsId "Transition Problem State"      "POST" "/problems/{sysId}/transition" $prbTransitionOp
Ensure-WsOperation $wsId "Transition Problem Task State" "POST" "/tasks/{sysId}/transition"    $taskTransitionOp

Write-Output "ServiceNow ICC provisioning complete on $base (Problem Workflow Base URI: $wsBaseUri)."
