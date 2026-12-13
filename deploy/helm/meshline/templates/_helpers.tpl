{{- define "meshline.fullname" -}}
{{- printf "%s-meshline" .Release.Name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
