# Local copies of credentials and private evidence must not inherit a shared folder ACL.
function Initialize-PrivateLocalDirectory([string]$Path) {
    $identities = @(
        [Security.Principal.WindowsIdentity]::GetCurrent().User
        [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    )
    if (!(Test-Path -LiteralPath $Path)) {
        New-Item -ItemType Directory -Path $Path -ErrorAction Stop | Out-Null
        $permissions = [Security.AccessControl.DirectorySecurity]::new()
        $permissions.SetAccessRuleProtection($true,$false)
        foreach ($sid in $identities) {
            $permissions.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
                $sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
        }
        Set-Acl -LiteralPath $Path -AclObject $permissions
    }
    $item = Get-Item -LiteralPath $Path -Force
    $permissions = Get-Acl -LiteralPath $Path
    $rules = $permissions.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])
    if (!$item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        !$permissions.AreAccessRulesProtected -or !$rules.Count -or
        @($rules | Where-Object { $_.IdentityReference.Value -notin $identities.Value }).Count) {
        throw '本机私有目录应仅限本人和系统访问，未继续。'
    }
}
