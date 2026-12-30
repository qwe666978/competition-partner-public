import { ApiError, errorMessage, http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type {
  MigrationContext,
  MigrationPreview,
  MigrationReceipt,
  MigrationRequest,
} from './types'

export const migrationApi = {
  async preview(id: string): Promise<MigrationPreview> {
    return (await http.get(`/me/teams/${encodeURIComponent(id)}/source-migration-preview`)).data
      .data
  },
  async context(id: string): Promise<MigrationContext> {
    const team = await teamApi.detail(id)
    const preview = await migrationApi.preview(id)
    let source: MigrationContext['source'] = null
    let sourceError = ''
    if (preview.latestPublicSource) {
      try {
        source = await moderationApi.publicDetail(team.scopeId)
      } catch (cause) {
        if (cause instanceof ApiError && [401, 403].includes(cause.status)) throw cause
        sourceError = errorMessage(cause)
      }
    }
    return { team, preview, source, sourceError }
  },
  async migrate(id: string, input: MigrationRequest, key: string): Promise<MigrationReceipt> {
    const body: MigrationRequest = {
      expectedVersion: input.expectedVersion,
      expectedBoundRevisionId: input.expectedBoundRevisionId,
      targetCompetitionRevisionId: input.targetCompetitionRevisionId,
      reason: input.reason,
      confirmed: input.confirmed,
      eligibilityAcknowledged: input.eligibilityAcknowledged,
    }
    return (
      await http.post(`/me/teams/${encodeURIComponent(id)}/source-migrations`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
