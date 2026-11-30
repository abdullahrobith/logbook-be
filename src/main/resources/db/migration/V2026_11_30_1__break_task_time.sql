-- Istirahat bukan lagi baris statis pada linimasa. Ia menjadi jenis task yang
-- disimpan pada jam yang diinput talent, sehingga field proyek, status, dan
-- ringkasan tidak diperlukan untuk task ini.
INSERT INTO public.task_types (code, name, sort_order, is_active)
SELECT 'ISTIRAHAT', 'Istirahat', 7, true
WHERE NOT EXISTS (
    SELECT 1
    FROM public.task_types
    WHERE UPPER(code) = 'ISTIRAHAT'
       OR UPPER(name) = 'ISTIRAHAT'
);

UPDATE public.task_types
SET is_active = true
WHERE UPPER(code) = 'ISTIRAHAT'
   OR UPPER(name) = 'ISTIRAHAT';

ALTER TABLE public.log_tasks ALTER COLUMN project_id DROP NOT NULL;
ALTER TABLE public.log_tasks ALTER COLUMN work_status_id DROP NOT NULL;
ALTER TABLE public.log_tasks ALTER COLUMN summary DROP NOT NULL;
