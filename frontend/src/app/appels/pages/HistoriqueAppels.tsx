import { useEffect, useState } from "react";
import {
  ArrowDownLeft,
  ArrowUpDown,
  ArrowUpRight,
  ChevronLeft,
  ChevronRight,
  Phone,
  Video,
  WifiOff,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { PageHeader } from "@/components/common/PageHeader";
import { errorMessage } from "@/services/api";
import { useCalls } from "../CallContext";
import { CallButtons } from "../components/CallButtons";
import { DIRECTION_LABELS, formatDuration, STATUS_LABELS } from "../format";
import {
  callService,
  type CallDirection,
  type CallHistoryPage,
  type CallStatus,
  type CallType,
} from "../services/callService";

const ALL = "ALL";
const TYPE_LABELS: Record<CallType, string> = { AUDIO: "Audio", VIDEO: "Vidéo" };
const HISTORY_STATUSES: CallStatus[] = ["COMPLETED", "MISSED", "REJECTED", "CANCELLED", "FAILED"];
const dateFormat = new Intl.DateTimeFormat("fr-FR", { dateStyle: "short", timeStyle: "short" });

function Filter({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: string;
  options: [string, string][];
  onChange: (v: string) => void;
}) {
  return (
    <Select value={value} onValueChange={onChange}>
      <SelectTrigger aria-label={label} className="w-full sm:w-44">
        <SelectValue />
      </SelectTrigger>
      <SelectContent>
        <SelectItem value={ALL}>{label} : tous</SelectItem>
        {options.map(([v, l]) => (
          <SelectItem key={v} value={v}>
            {l}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}

export function HistoriqueAppels() {
  const { connected, availability, historyVersion } = useCalls();
  const [filters, setFilters] = useState({ callType: ALL, status: ALL, direction: ALL });
  const [sort, setSort] = useState<"ASC" | "DESC">("DESC");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<CallHistoryPage | null>(null);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    let stale = false;
    const only = <T extends string>(v: string) => (v === ALL ? undefined : (v as T));
    callService
      .history({
        callType: only<CallType>(filters.callType),
        status: only<CallStatus>(filters.status),
        direction: only<CallDirection>(filters.direction),
        sort,
        page,
        size: 20,
      })
      .then((d) => {
        if (stale) return;
        setData(d);
        setError("");
      })
      .catch((e) => !stale && setError(errorMessage(e)));
    return () => {
      stale = true;
    };
  }, [filters, sort, page, historyVersion, retry, availability?.code]);

  const filter = (key: keyof typeof filters) => (v: string) => {
    setFilters((f) => ({ ...f, [key]: v }));
    setPage(0);
    setData(null);
  };

  const notice =
    availability?.message ??
    (connected
      ? null
      : "Connexion au service d'appel… Les appels entrants ne sonnent pas pour le moment.");

  return (
    <div>
      <PageHeader title="Appels" description="Historique de vos appels audio et vidéo." />
      {notice && notice !== error && (
        <p
          role="status"
          className="mb-3 flex items-center gap-2 rounded-lg border bg-muted/30 p-3 text-sm text-muted-foreground"
        >
          <WifiOff className="h-4 w-4 shrink-0" />
          {notice}
        </p>
      )}
      <div className="mb-3 flex flex-col gap-2 sm:flex-row">
        <Filter
          label="Type"
          value={filters.callType}
          options={Object.entries(TYPE_LABELS)}
          onChange={filter("callType")}
        />
        <Filter
          label="Sens"
          value={filters.direction}
          options={Object.entries(DIRECTION_LABELS)}
          onChange={filter("direction")}
        />
        <Filter
          label="Statut"
          value={filters.status}
          options={HISTORY_STATUSES.map((s) => [s, STATUS_LABELS[s]])}
          onChange={filter("status")}
        />
        <div className="self-center text-xs text-muted-foreground sm:ml-auto">
          {data?.totalElements ?? 0} appel{(data?.totalElements ?? 0) > 1 ? "s" : ""}
        </div>
      </div>
      <div className="overflow-hidden rounded-lg border bg-card shadow-soft">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Correspondant</TableHead>
              <TableHead>Type</TableHead>
              <TableHead>Sens</TableHead>
              <TableHead>Statut</TableHead>
              <TableHead>
                <button
                  className="inline-flex items-center gap-1 hover:text-foreground"
                  onClick={() => {
                    setSort(sort === "DESC" ? "ASC" : "DESC");
                    setPage(0);
                  }}
                >
                  Date <ArrowUpDown className="h-3 w-3 opacity-50" />
                </button>
              </TableHead>
              <TableHead>Durée</TableHead>
              <TableHead className="w-[1%] text-right">Rappeler</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {error || !data?.content.length ? (
              <TableRow>
                <TableCell colSpan={7} className="h-24 text-center text-sm text-muted-foreground">
                  {error ? (
                    <span className="inline-flex flex-col items-center gap-2">
                      {error}
                      <Button size="sm" variant="outline" onClick={() => setRetry((n) => n + 1)}>
                        Réessayer
                      </Button>
                    </span>
                  ) : data ? (
                    "Aucun appel"
                  ) : (
                    <Skeleton className="h-4 w-full" />
                  )}
                </TableCell>
              </TableRow>
            ) : (
              data.content.map((c) => {
                const name = c.peerDisplayName || `Utilisateur n° ${c.peerId}`;
                const TypeIcon = c.callType === "VIDEO" ? Video : Phone;
                const DirectionIcon = c.direction === "INCOMING" ? ArrowDownLeft : ArrowUpRight;
                return (
                  <TableRow key={c.callReference}>
                    <TableCell className="font-medium">{name}</TableCell>
                    <TableCell>
                      <span className="inline-flex items-center gap-1">
                        <TypeIcon className="h-3.5 w-3.5" /> {TYPE_LABELS[c.callType]}
                      </span>
                    </TableCell>
                    <TableCell>
                      <span className="inline-flex items-center gap-1">
                        <DirectionIcon className="h-3.5 w-3.5" /> {DIRECTION_LABELS[c.direction]}
                      </span>
                    </TableCell>
                    <TableCell>
                      <Badge
                        variant={
                          c.callStatus === "MISSED" || c.callStatus === "FAILED"
                            ? "destructive"
                            : "secondary"
                        }
                      >
                        {STATUS_LABELS[c.callStatus]}
                      </Badge>
                    </TableCell>
                    <TableCell className="whitespace-nowrap">
                      {dateFormat.format(new Date(c.initiatedAt))}
                    </TableCell>
                    <TableCell className="tabular-nums">
                      {c.durationSeconds ? formatDuration(c.durationSeconds) : "—"}
                    </TableCell>
                    <TableCell>
                      <div className="flex justify-end gap-1">
                        <CallButtons userId={c.peerId} name={name} />
                      </div>
                    </TableCell>
                  </TableRow>
                );
              })
            )}
          </TableBody>
        </Table>
      </div>
      <div className="mt-3 flex items-center justify-between text-sm text-muted-foreground">
        <span>
          Page {page + 1} / {Math.max(1, data?.totalPages ?? 1)}
        </span>
        <div className="flex gap-1">
          <Button
            size="sm"
            variant="outline"
            aria-label="Page précédente"
            disabled={page === 0}
            onClick={() => setPage(page - 1)}
          >
            <ChevronLeft className="h-4 w-4" />
          </Button>
          <Button
            size="sm"
            variant="outline"
            aria-label="Page suivante"
            disabled={!data || page + 1 >= data.totalPages}
            onClick={() => setPage(page + 1)}
          >
            <ChevronRight className="h-4 w-4" />
          </Button>
        </div>
      </div>
    </div>
  );
}
