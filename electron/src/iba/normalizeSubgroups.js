export default function normalizeSubgroups(groups) {
  let changed = false;
  const next = groups.map((group) => {
    const used = new Set(group.objects.map((item) => item.subgroupId).filter(Boolean));
    const current = group.subgroups || [];
    const subgroups = current
      .filter((subgroup) => used.has(subgroup.id))
      .map((subgroup, index) => {
        const label = `Subgroup ${index + 1}`;
        return subgroup.label === label ? subgroup : { ...subgroup, label };
      });
    if (subgroups.length === current.length && subgroups.every((subgroup, index) => subgroup === current[index])) return group;
    changed = true;
    return { ...group, subgroups };
  });
  return changed ? next : groups;
}
